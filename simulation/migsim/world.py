"""The *true* world: what really happens to each simulated person, day by day.

Nothing here is what the app sees. ``observe.py`` turns this into app records.

Physical picture (doc 3.1): a leaky capacitor. Each trigger charges a load
Z_k (an exponentially weighted moving average of the daily exposure x_k):

    Z_k[t] = (1 - lam_k) * Z_k[t-1] + lam_k * x_k[t]

A small lam_k means a long memory (slow trigger), lam_k = 1 means "yesterday only".
The chance that an attack starts on day t is

    logit P(onset[t]) = alpha_i + sum_k beta_ki * Z_k[t-1] + f(d) + gamma * cycle[t]
                        + beta_int * drop[t-1] * poor_sleep[t-1]

where d = days since the last attack started. f(d) is the moving breakdown
threshold: a short cluster bump, then refractory recovery.
"""

import numpy as np
import pandas as pd

from .params import WorldParams


def expit(x):
    return 1.0 / (1.0 + np.exp(-x))


def f_days_since(d, p: WorldParams):
    """True threshold curve over days since last attack (defined for d >= 2)."""
    d = np.asarray(d, dtype=float)
    return p.f_c1 * np.exp(-(d - 2) / p.f_tau1) - p.f_c2 * np.exp(-(d - 2) / p.f_tau2)


def ewma(x, lam):
    """Leaky load: Z[t] = (1-lam) Z[t-1] + lam x[t], started at the series mean.

    lam is the weight on the newest day (see params.py): lam=1 -> yesterday only.
    """
    z = np.empty_like(x, dtype=float)
    prev = float(np.mean(x))
    for t, xt in enumerate(x):
        prev = (1 - lam) * prev + lam * xt
        z[t] = prev
    return z


def _exposures(n, rng, p: WorldParams):
    """Daily exposures for one person (true values)."""
    # Stress: AR(1) around a personal mean, kept on a 0-10 scale.
    mu = rng.normal(4.5, 1.0)
    stress = np.empty(n)
    s = mu
    for t in range(n):
        s = mu + 0.7 * (s - mu) + rng.normal(0, 1.5)
        stress[t] = np.clip(np.round(s), 0, 10)
    letdown = np.maximum(0.0, np.r_[0.0, -np.diff(stress)])  # size of stress *drop*

    awakenings = rng.poisson(1.2, n).astype(float)
    sleep_mean = rng.normal(7.0, 0.5)
    sleep_hours = rng.normal(sleep_mean, 0.9, n)
    sleep_dev = np.abs(sleep_hours - sleep_mean)
    alcohol = (rng.random(n) < rng.uniform(0.05, 0.2)).astype(float)

    # Barometric pressure (hPa): slow AR(1) weather with occasional fronts.
    pressure = np.empty(n)
    pr = 1010.0
    for t in range(n):
        pr = 1010 + 0.8 * (pr - 1010) + rng.normal(0, 3.5)
        pressure[t] = pr
    pressure_drop = (np.r_[0.0, -np.diff(pressure)] > 5).astype(float)

    return dict(stress=stress, letdown=letdown, awakenings=awakenings,
                sleep_hours=sleep_hours, sleep_dev=sleep_dev, alcohol=alcohol,
                pressure=pressure, pressure_drop=pressure_drop, sleep_mean=sleep_mean)


def _hidden_spells(n, x, rng, p: WorldParams):
    """Unrecorded 'away / exhausted' spells (v2.1 stress test).

    Uses its own random stream, so switching spells on leaves every other draw of
    the person unchanged. During a spell sleep varies more and alcohol is likelier.
    """
    spell = np.zeros(n)
    on = False
    for t in range(n):
        on = (rng.random() >= p.spell_end_p) if on else (rng.random() < p.spell_start_p)
        spell[t] = on
    if spell.any():
        m = x["sleep_mean"]
        stretched = m + (x["sleep_hours"] - m) * (p.spell_sleep_sd / 0.9)
        x["sleep_hours"] = np.where(spell == 1, stretched, x["sleep_hours"])
        x["sleep_dev"] = np.abs(x["sleep_hours"] - m)
        extra = (rng.random(n) < p.spell_alcohol_add) & (spell == 1)
        x["alcohol"] = np.maximum(x["alcohol"], extra.astype(float))
    return spell


def _disturb(x, prodrome, sleep_mean, rng, p: WorldParams):
    """Reverse causation: the coming attack disturbs the day before it."""
    n = len(prodrome)
    on = prodrome.astype(float)
    x["awakenings"] = x["awakenings"] + on * rng.poisson(p.disturb_awakenings, n)
    x["sleep_hours"] = x["sleep_hours"] + on * p.disturb_sleep_h * rng.choice([-1.0, 1.0], n)
    x["sleep_dev"] = np.abs(x["sleep_hours"] - sleep_mean)
    x["stress"] = np.clip(np.round(x["stress"] + on * p.disturb_stress), 0, 10)
    x["letdown"] = np.maximum(0.0, np.r_[0.0, -np.diff(x["stress"])])


def _cycle_window(n, rng, p: WorldParams):
    """1 on days -2..+3 around a period start (natural cycles), else 0."""
    if rng.random() >= p.frac_natural_cycle:
        return np.zeros(n), "not_applicable"
    length = int(np.clip(round(rng.normal(28, 2)), 24, 34))
    first_start = rng.integers(0, length)
    win = np.zeros(n)
    for start in range(first_start - length, n + length, length):
        lo, hi = max(start - 2, 0), min(start + 3, n - 1)
        if lo <= hi:
            win[lo:hi + 1] = 1.0
    return win, "natural"


def simulate_world(p: WorldParams | None = None, seed: int = 0) -> pd.DataFrame:
    """Return one row per (user, day) with the true exposures and outcomes."""
    p = p or WorldParams()
    rng = np.random.default_rng(seed)
    n = p.n_days
    rows = []

    for i in range(p.n_users):
        x = _exposures(n, rng, p)
        spell = (_hidden_spells(n, x, np.random.default_rng([seed, i, 7]), p)
                 if p.hidden_spells else np.zeros(n))
        sleep_mean = x.pop("sleep_mean")
        cycle, cycle_type = _cycle_window(n, rng, p)
        alpha = rng.normal(p.alpha_mean, p.alpha_sd)

        # Personal slopes (truth has random slopes around the population mean).
        betas = {k: rng.normal(b, abs(b) * p.slope_sd_frac) for k, (b, _) in p.triggers.items()}
        gamma = p.gamma_cycle
        if p.active_prob < 1:       # own random stream: other draws stay unchanged
            on = np.random.default_rng([seed, i, 11]).random(len(betas) + 1) < p.active_prob
            betas = {k: b * a / p.active_prob for (k, b), a in zip(betas.items(), on)}
            gamma = gamma * on[-1] / p.active_prob
        loads = {k: ewma(x[k], lam) for k, (_, lam) in p.triggers.items()}
        poor_sleep = (x["awakenings"] >= 3).astype(float)

        onset = np.zeros(n, dtype=int)
        recur = np.zeros(n, dtype=int)
        days_since = np.full(n, 30, dtype=int)  # value of d used for day t
        last = -30
        for t in range(1, n):
            d = min(t - last, 30)
            days_since[t] = d
            if d == 1:
                # Inside the 48 h window: the same attack may come back, but no new one.
                recur[t] = rng.random() < p.p_recurrence
                continue
            eta = alpha + gamma * cycle[t] + f_days_since(d, p)
            eta += sum(betas[k] * loads[k][t - 1] for k in betas)
            eta += p.beta_drop_x_poor_sleep * x["pressure_drop"][t - 1] * poor_sleep[t - 1]
            eta += p.spell_risk * spell[t - 1]     # unmeasured; 0 unless spells are on
            if rng.random() < expit(eta):
                onset[t] = 1
                last = t

        # Premonitory symptoms on day t are caused by an attack starting on day t+1.
        attack_tomorrow = np.r_[onset[1:], 0]
        prodrome = (attack_tomorrow == 1) & (rng.random(n) < p.p_prodrome)
        symptoms = rng.binomial(9, p.baseline_symptom_p, n)
        symptoms = np.where(prodrome, 1 + rng.binomial(8, p.prodrome_symptom_p, n), symptoms)

        if p.prodrome_disturbs:
            _disturb(x, prodrome, sleep_mean, np.random.default_rng([seed, i, 13]), p)

        df = pd.DataFrame({
            "user": i, "day": np.arange(n), "cycle_type": cycle_type,
            **x, "cycle_window": cycle, "symptoms": symptoms, "prodrome": prodrome.astype(int),
            "onset": onset, "recurrence": recur, "days_since": days_since,
            "spell": spell.astype(int),
            **{f"true_{k}": b for k, b in betas.items()}, "true_cycle": gamma,
        })
        rows.append(df)

    return pd.concat(rows, ignore_index=True)

