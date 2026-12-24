"""Build model-ready tables from app records, in three ways.

Every row is "evening cutoff of day t -> did an attack event start on day t+1?".
Rows exist for EVERY day; ``in_model`` marks the rows a pipeline may train on.

* ``oracle`` - uses the TRUE world (no recording problems). Not available in real
               life; it is the target the other two should hit.
* ``naive``  - what a straightforward app would do:
                 - nothing entered  ->  nothing happened (stress 0, no symptoms ...)
                 - event = any headache day (aborted attacks don't count, a headache
                   coming back the next day counts as a new attack)
                 - every symptom entry used, whenever it was typed
* ``v2``     - the rules of the design doc:
                 - C-1: early-treated attacks are events. How a "prodrome only"
                        treatment (no pain yet) is labelled is decided later by
                        ``label_variant`` (options a-d, design doc v2.1)
                 - N-1: a headache within 48 h of the last attack is the same attack,
                        and days inside that window are not predicted
                 - C-2: only entries made before the cutoff (no back-filled symptoms)
                 - C-3: a day with no check-in is MISSING, never "headache-free"

GAP RULE (v2.1): on a day with no entry, each trigger's exposure x is replaced by
the person's running mean of what they logged BEFORE that day. Because
Z = (1-lam) Z + lam x, this makes the load decay toward the person's own baseline at
the trigger's own speed. Symptoms on a skipped day are filled the same way when the
app must still make a prediction.

The leaky loads use the same lambda per trigger class as the truth, because the doc
fixes lambda from the literature instead of learning it (M-3).
"""

import numpy as np
import pandas as pd

from .params import WorldParams

TRIGGERS = ["letdown", "awakenings", "sleep_dev", "alcohol", "pressure_drop"]
D_BINS = {"d_1": (1, 1), "d_2": (2, 2), "d_3": (3, 3), "d_4_5": (4, 5),
          "d_6_8": (6, 8), "d_9_14": (9, 14)}           # reference group: d >= 15
LABELS = {
    "a": "prodrome-only treatment counts as an attack (v2 as written)",
    "b": "prodrome-only treatment counts as no attack",
    "c": "prodrome-only treatment days left out of training",
    "d": "prodrome-only treatment counts as half an attack (fixed weight 0.5)",
}


def d_bin_names(include_d1: bool):
    names = [k for k in D_BINS if k != "d_1"]
    return (["d_1"] + names) if include_d1 else names


def _d_bins(d, include_d1):
    return {k: ((d >= D_BINS[k][0]) & (d <= D_BINS[k][1])).astype(float)
            for k in d_bin_names(include_d1)}


def ewma_with_gaps(x, lam, prior=0.0, prior_days=3.0):
    """Leaky load Z[t] = (1-lam) Z[t-1] + lam x[t] that tolerates missing days.

    lam is the weight on the NEWEST day (lam = 1: yesterday only). A missing x[t]
    (NaN) is replaced by the running mean of the values logged before day t, with a
    weak prior worth ``prior_days`` days. Prospective: never looks ahead.
    """
    z = np.empty(len(x))
    prev, s, c = prior, prior * prior_days, prior_days
    for t, xt in enumerate(x):
        val = s / c if np.isnan(xt) else xt
        prev = (1 - lam) * prev + lam * val
        z[t] = prev
        if not np.isnan(xt):
            s += xt
            c += 1
    return z


def _running_mean(x, prior, prior_n=7):
    """Mean of observed values strictly before each day (NaN ignored)."""
    vals = np.nan_to_num(x, nan=0.0)
    obs = (~np.isnan(x)).astype(float)
    s = np.r_[0.0, np.cumsum(vals)[:-1]] + prior * prior_n
    c = np.r_[0.0, np.cumsum(obs)[:-1]] + prior_n
    return s / c


def _fill_running(x, prior, prior_n=7):
    """x with each NaN replaced by the running mean of earlier logged values."""
    return np.where(np.isnan(x), _running_mean(x, prior, prior_n), x)


def _days_since(starts):
    """d[t] = days from the latest event start at or before t-1 to day t, capped at 30."""
    n = len(starts)
    d = np.full(n, 30, dtype=int)
    last = -30
    for t in range(n):
        d[t] = min(t - last, 30)
        if starts[t]:
            last = t
    return d


def _rule_48h(events):
    """N-1: an event is a new attack only if no attack started the day before."""
    starts = np.zeros(len(events), bool)
    for t in range(len(events)):
        starts[t] = events[t] and not (t >= 1 and starts[t - 1])
    return starts


def build(obs: pd.DataFrame, mode: str, p: WorldParams | None = None) -> pd.DataFrame:
    if mode not in ("oracle", "naive", "v2"):
        raise ValueError(mode)
    p = p or WorldParams()
    lam = {k: l for k, (_, l) in p.triggers.items()}
    out = [_build_user(u.reset_index(drop=True), mode, lam) for _, u in obs.groupby("user", sort=False)]
    return pd.concat(out, ignore_index=True)


def _clock_columns(starts, nxt, t_idx, suffix, include_d1):
    """Days-since bins, the 30-day count and the raw d for day t+1, under one clock."""
    d = _days_since(starts)
    cols = {f"{k}{suffix}": v for k, v in _d_bins(d[nxt], include_d1).items()}
    cols[f"d_next{suffix}"] = d[nxt]
    cols[f"count30{suffix}"] = pd.Series(starts.astype(float)).rolling(30, min_periods=1).sum().to_numpy()[t_idx]
    cols[f"y{suffix}"] = starts[nxt].astype(int)
    return cols


def _build_user(u: pd.DataFrame, mode: str, lam: dict) -> pd.DataFrame:
    n = len(u)
    t_idx = np.arange(n - 1)
    nxt = t_idx + 1
    true_start = u["onset"].to_numpy()                 # includes later-aborted attacks
    true_d = _days_since(true_start)
    checkin = u["checkin"].to_numpy().astype(bool) if "checkin" in u else np.ones(n, bool)

    if mode == "oracle":
        stress = u["stress"].to_numpy(float)
        awak = u["awakenings"].to_numpy(float)
        sleep = u["sleep_hours"].to_numpy(float)
        alcohol = u["alcohol"].to_numpy(float)
        symptoms = u["symptoms"].to_numpy(float)
        symptoms_cutoff = symptoms
    else:
        stress = u["stress_obs"].to_numpy(float)
        awak = u["awakenings_obs"].to_numpy(float)
        sleep = u["sleep_obs"].to_numpy(float)
        alcohol = u["alcohol_obs"].to_numpy(float)
        prosp = u["symptoms_prosp_obs"].to_numpy(float)
        retro = u["symptoms_retro_obs"].to_numpy(float)
        headache = u["headache_logged"].to_numpy().astype(bool)
        aborted = u["aborted_logged"].to_numpy().astype(bool)
        pain = u["pain_started_logged"].to_numpy().astype(bool)
        if mode == "naive":
            stress, awak, alcohol = (np.nan_to_num(a, nan=0.0) for a in (stress, awak, alcohol))
            symptoms = np.nan_to_num(prosp, nan=0.0) + retro      # all entries, any time
            symptoms_cutoff = np.nan_to_num(prosp, nan=0.0)        # what existed at cutoff
        else:
            symptoms = prosp                                       # C-2: prospective only
            symptoms_cutoff = _fill_running(prosp, prior=0.6)      # gap rule for predicting

    # --- features at the cutoff of day t -----------------------------------------
    sleep_mean = _running_mean(sleep, prior=7.0)
    sleep_dev = np.abs(sleep - sleep_mean)
    letdown = np.maximum(0.0, np.r_[np.nan, stress[:-1]] - stress)  # NaN if a day is missing
    letdown[0] = 0.0
    if mode == "naive":
        sleep_dev = np.nan_to_num(sleep_dev, nan=0.0)
        letdown = np.nan_to_num(letdown, nan=0.0)

    raw = {"letdown": letdown, "awakenings": awak, "sleep_dev": sleep_dev,
           "alcohol": alcohol, "pressure_drop": u["pressure_drop"].to_numpy(float)}
    feats = {"Z_" + k: ewma_with_gaps(raw[k], lam[k]) for k in TRIGGERS}
    feats["drop_x_poor_sleep"] = raw["pressure_drop"] * (np.nan_to_num(awak, nan=0.0) >= 3)
    feats["symptoms"] = symptoms
    feats["symptoms_at_cutoff"] = symptoms_cutoff
    feats["stress_today"] = stress

    df = pd.DataFrame({k: v[t_idx] for k, v in feats.items()})
    df["cycle_next"] = u["cycle_window"].to_numpy(float)[nxt]   # known in advance
    df["user"] = u["user"].iloc[0]
    df["day"] = t_idx
    df["truth_y"] = true_start[nxt]
    df["truth_eligible"] = (true_d[nxt] >= 2).astype(int)
    df["checkin_today"] = checkin[t_idx].astype(int)

    if mode == "oracle":
        df = df.assign(**_clock_columns(true_start.astype(bool), nxt, t_idx, "", False))
        df["in_model"] = (df["d_next"] >= 2).astype(int)
        return df

    if mode == "naive":
        df = df.assign(**_clock_columns(headache, nxt, t_idx, "", True))
        df["in_model"] = 1
        return df

    # ---- v2: two clocks, so label_variant can pick (a) or (b)-(d) cheaply --------
    ponly = aborted & ~pain                       # treated on symptoms only, no pain
    events_a = headache | aborted                 # every early treatment is an event
    events_b = headache | (aborted & pain)        # only treatments after pain began
    df = df.assign(**_clock_columns(_rule_48h(events_a), nxt, t_idx, "_a", False))
    df = df.assign(**_clock_columns(_rule_48h(events_b), nxt, t_idx, "_b", False))
    df["ponly_next"] = ponly[nxt].astype(int)
    known = checkin | events_a                    # C-3: otherwise tomorrow is unknown
    df["checkin_next"] = checkin[nxt].astype(int)
    df["event_logged_next"] = events_a[nxt].astype(int)
    df["row_ok"] = (checkin[t_idx] & known[nxt]).astype(int)
    return df


def label_variant(v2: pd.DataFrame, label: str, frac_weight: float = 0.5) -> pd.DataFrame:
    """Turn the v2 table into one of the four C-1 labelling options (design doc v2.1).

    a: prodrome-only treatment = attack (clock resets)
    b: prodrome-only treatment = no attack
    c: rows predicting a prodrome-only treatment day are left out of training
    d: each such row enters twice, as attack and as no attack, each with weight
       frac_weight and 1 - frac_weight. The weight is FIXED (0.5), not the true
       share of real attacks, because the app cannot know that share.
    Options b-d use the clock that ignores prodrome-only treatments.
    """
    if label not in LABELS:
        raise ValueError(label)
    sfx = "_a" if label == "a" else "_b"
    out = v2.copy()
    for k in d_bin_names(False) + ["d_next", "count30", "y"]:
        out[k] = out[k + sfx]
    keep = (out["row_ok"] == 1) & (out["d_next"] >= 2)
    if label == "c":
        keep &= out["ponly_next"] == 0
    out["in_model"] = keep.astype(int)
    out["dup"] = 0
    if label == "d":
        if "weight" not in out:
            out["weight"] = 1.0
        rows = (out["ponly_next"] == 1) & keep
        as_attack = out[rows].copy()
        as_attack["y"] = 1
        as_attack["weight"] *= frac_weight
        as_attack["dup"] = 1                       # extra copy: never scored
        out.loc[rows, "weight"] *= (1 - frac_weight)
        out = pd.concat([out, as_attack], ignore_index=True)
    return out


def passive_table(v2: pd.DataFrame) -> pd.DataFrame:
    """Table for a phone-only model usable on days with no check-in.

    Uses only what exists without a check-in (cycle, weather, the attack log), so
    it can train on EVERY day: an unlogged day counts as no attack, which is nearly
    right because attacks are logged far more often than calm days.
    """
    out = v2.copy()
    for k in d_bin_names(False) + ["d_next", "count30", "y"]:
        out[k] = out[k + "_b"]
    out["in_model"] = (out["d_next"] >= 2).astype(int)
    out["weight"] = 1.0
    out["dup"] = 0
    return out
