"""Build model-ready tables from app records, in three ways.

Every row is "evening cutoff of day t -> did an attack event start on day t+1?".

* ``oracle`` - uses the TRUE world (no recording problems). Not available in real
               life; it is the target the other two should hit.
* ``naive``  - what a straightforward app would do:
                 - nothing entered  ->  nothing happened (stress 0, no symptoms ...)
                 - event = any headache day (aborted attacks don't count, a headache
                   coming back the next day counts as a new attack)
                 - every symptom entry used, whenever it was typed
* ``v2``     - the rules of design doc v2:
                 - C-1: an early-treated / aborted attack IS an event
                 - N-1: a headache within 48 h of the last attack is the same attack,
                        and days inside that window are not predicted
                 - C-2: only entries made before the cutoff (no back-filled symptoms)
                 - C-3: a day with no check-in is MISSING, never "headache-free";
                        loads skip over gaps; the intercept is corrected for how
                        often this user logs calm days

The leaky loads use the same lambda per trigger class as the truth, because the doc
fixes lambda from the literature instead of learning it (M-3).
"""

import numpy as np
import pandas as pd

from .params import WorldParams

TRIGGERS = ["letdown", "awakenings", "sleep_dev", "alcohol", "pressure_drop"]


def d_bin_names(include_d1: bool):
    names = ["d_2", "d_3", "d_4_5", "d_6_8", "d_9_14"]  # reference group: d >= 15
    return (["d_1"] + names) if include_d1 else names


def _d_bins(d, include_d1):
    edges = {"d_1": (1, 1), "d_2": (2, 2), "d_3": (3, 3), "d_4_5": (4, 5),
             "d_6_8": (6, 8), "d_9_14": (9, 14)}
    return {k: ((d >= edges[k][0]) & (d <= edges[k][1])).astype(float)
            for k in d_bin_names(include_d1)}


def _ewma_skip(x, lam, prior):
    """Leaky load that tolerates gaps: a missing day is filled with the person's
    running mean of what they *did* log before it (prospective, no peeking)."""
    z = np.empty(len(x))
    prev, s, c = prior, prior * 3, 3.0  # weak prior worth 3 days
    for t, xt in enumerate(x):
        fill = s / c
        val = fill if np.isnan(xt) else xt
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


def build(obs: pd.DataFrame, mode: str, p: WorldParams | None = None) -> pd.DataFrame:
    if mode not in ("oracle", "naive", "v2"):
        raise ValueError(mode)
    p = p or WorldParams()
    lam = {k: l for k, (_, l) in p.triggers.items()}
    out = [_build_user(u.reset_index(drop=True), mode, lam) for _, u in obs.groupby("user", sort=False)]
    return pd.concat(out, ignore_index=True)


def _build_user(u: pd.DataFrame, mode: str, lam: dict) -> pd.DataFrame:
    n = len(u)
    true_start = u["onset"].to_numpy()                 # includes later-aborted attacks
    true_d = _days_since(true_start)

    if mode == "oracle":
        stress = u["stress"].to_numpy(float)
        awak = u["awakenings"].to_numpy(float)
        sleep = u["sleep_hours"].to_numpy(float)
        alcohol = u["alcohol"].to_numpy(float)
        symptoms = u["symptoms"].to_numpy(float)
        starts = true_start.astype(bool)
        y_day = true_start
        known = np.ones(n, bool)
        row_ok = np.ones(n, bool)
    else:
        stress = u["stress_obs"].to_numpy(float)
        awak = u["awakenings_obs"].to_numpy(float)
        sleep = u["sleep_obs"].to_numpy(float)
        alcohol = u["alcohol_obs"].to_numpy(float)
        prosp = u["symptoms_prosp_obs"].to_numpy(float)
        retro = u["symptoms_retro_obs"].to_numpy(float)
        headache = u["headache_logged"].to_numpy().astype(bool)
        aborted = u["aborted_logged"].to_numpy().astype(bool)
        checkin = u["checkin"].to_numpy().astype(bool)

        if mode == "naive":
            stress, awak, alcohol = (np.nan_to_num(a, nan=0.0) for a in (stress, awak, alcohol))
            symptoms = np.nan_to_num(prosp, nan=0.0) + retro      # all entries, any time
            starts = headache                                       # every headache day
            y_day = headache.astype(int)
            known = np.ones(n, bool)                                # silence = no headache
            row_ok = np.ones(n, bool)
        else:  # v2
            symptoms = prosp                                        # C-2: prospective only
            any_event = headache | aborted                          # C-1
            starts = np.zeros(n, bool)
            for t in range(n):                                      # N-1: 48 h rule
                starts[t] = any_event[t] and not (t >= 1 and starts[t - 1])
            y_day = starts.astype(int)
            known = checkin | any_event                             # C-3: else missing
            row_ok = checkin.copy()

    # --- features at the cutoff of day t -----------------------------------------
    sleep_mean = _running_mean(sleep, prior=7.0)
    sleep_dev = np.abs(sleep - sleep_mean)
    prev_stress = np.r_[np.nan, stress[:-1]]
    letdown = np.maximum(0.0, prev_stress - stress)  # NaN if either day missing
    if mode == "naive":
        sleep_dev = np.nan_to_num(sleep_dev, nan=0.0)
        letdown = np.nan_to_num(letdown, nan=0.0)
    if mode != "oracle":
        letdown[0] = 0.0 if mode == "naive" else np.nan
    else:
        letdown[0] = 0.0

    raw = {"letdown": letdown, "awakenings": awak, "sleep_dev": sleep_dev,
           "alcohol": alcohol, "pressure_drop": u["pressure_drop"].to_numpy(float)}
    feats = {}
    for k in TRIGGERS:
        # Same load formula for every pipeline; only v2 tables contain NaN gaps.
        feats["Z_" + k] = _ewma_skip(raw[k], lam[k], prior=0.0)
    feats["drop_x_poor_sleep"] = raw["pressure_drop"] * (np.nan_to_num(awak, nan=0.0) >= 3)
    feats["symptoms"] = symptoms
    # What the symptom count looked like AT the cutoff (back-filled entries don't
    # exist yet). Used when scoring predictions, so no pipeline can peek ahead.
    feats["symptoms_at_cutoff"] = (u["symptoms"].to_numpy(float) if mode == "oracle"
                                   else np.nan_to_num(u["symptoms_prosp_obs"].to_numpy(float), nan=0.0))
    feats["stress_today"] = stress

    d_own = _days_since(starts)  # the pipeline's own idea of "days since last attack"

    # --- shift so that row t predicts day t+1 ----------------------------------
    t_idx = np.arange(n - 1)
    nxt = t_idx + 1
    df = pd.DataFrame({k: v[t_idx] for k, v in feats.items()})
    df["cycle_next"] = u["cycle_window"].to_numpy(float)[nxt]   # known in advance
    d_next = d_own[nxt]
    for k, v in _d_bins(d_next, include_d1=(mode == "naive")).items():
        df[k] = v
    df["d_next"] = d_next
    df["count30"] = pd.Series(y_day).rolling(30, min_periods=1).sum().to_numpy()[t_idx]

    df["y"] = y_day[nxt]
    df["user"] = u["user"].iloc[0]
    df["day"] = t_idx
    df["truth_y"] = true_start[nxt]
    df["truth_eligible"] = (true_d[nxt] >= 2).astype(int)
    df["checkin_today"] = (u["checkin"].to_numpy()[t_idx] if "checkin" in u else np.ones(n - 1)).astype(int)
    if mode == "v2":
        # Was tomorrow's outcome known only because the user checked in (a calm day),
        # or because an event was logged? Needed for the logging-propensity weights.
        df["checkin_next"] = checkin[nxt].astype(int)
        df["event_logged_next"] = any_event[nxt].astype(int)

    keep = row_ok[t_idx] & known[nxt]
    if mode == "v2":
        keep &= d_next >= 2                       # inside the 48 h window: don't predict
        # A stress drop needs two logged days; when yesterday is missing the load
        # simply carries on from the running fill (no row is thrown away).
    elif mode == "oracle":
        keep &= d_next >= 2
    df["in_model"] = keep.astype(int)
    return df
