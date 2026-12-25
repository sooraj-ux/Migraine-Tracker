"""Stage 3 jobs. Each function runs one seed; ``run_stage3.py`` runs many.

phone_job   one person's phone, re-fitted every month for 3 years
gap_job     where the coverage gap under messy logging comes from
stress_job  warning phase disturbs sleep/stress; wrong lambda
"""

from dataclasses import replace
from functools import lru_cache

import numpy as np
import pandas as pd

from .features import build, d_bin_names, label_variant
from .model import (TRIGGER_COLS, add_logging_offset, add_logging_weights, expit, fit_logit,
                    model_columns, score)
from .observe import observe
from .params import ObsParams, WorldParams
from .phone import OWN, SHIPPED, map_fit, to_arrays
from .world import simulate_world

MONTHS = np.arange(1, 37)
Q = 0.6                                   # chance that a trigger affects a person
MESSY = ObsParams(early_treatment=True, mnar_logging=True, retrospective_symptoms=True)
WORLDS = {"shared": {}, "personal": dict(active_prob=Q),
          "personal+spells": dict(active_prob=Q, hidden_spells=True, spell_risk=1.0)}
TRUTH_COLS = ["true_letdown", "true_awakenings", "true_sleep_dev", "true_alcohol",
              "true_pressure_drop", "true_cycle"]      # same order as phone.OWN
POP = np.array([0.15, 0.25, 0.30, 0.40, 0.15, 0.80])   # population averages


def report_table(world, wp, data, seed):
    """Training rows for the trigger report (label c, no symptoms, offset)."""
    if data == "perfect":
        return build(world, "oracle", wp)
    v2 = build(observe(world, MESSY, seed=seed + 10_000), "v2", wp)
    return label_variant(add_logging_offset(v2), "c")


@lru_cache(maxsize=None)
def shipped_values(world_name, data):
    """Population terms the app ships, learned once on a separate cohort of 400."""
    wp = WorldParams(n_users=400, **WORLDS[world_name])
    w = simulate_world(wp, seed=900)
    m = fit_logit(report_table(w, wp, data, 900), model_columns("v2", False))
    return pd.Series(m.b, index=m.cols), float(np.median(m.a))


def priors(world_name, a0):
    """Prior mean and sd for [baseline, five triggers, cycle].

    neutral : 0 +- 0.5. The person's own data must do all the talking.
    doc     : literature value x 0.5, +- 0.5 (design doc 3.3)
    pilot   : the true population mean and person-to-person spread, i.e. what a
              large pilot would eventually teach us (best case)
    """
    if world_name == "shared":
        sd = np.r_[0.3 * POP[:5], 0.05]
    else:
        jitter = np.r_[np.full(5, 0.3), 0.0]
        sd = np.sqrt((POP / Q) ** 2 * (1 + jitter ** 2) * Q - POP ** 2)
    out = {"neutral": (np.zeros(6), np.full(6, 0.5)), "doc": (0.5 * POP, np.full(6, 0.5)),
           "pilot": (POP, sd)}
    return {k: (np.r_[a0, m], np.r_[0.6, s]) for k, (m, s) in out.items()}


def phone_job(seed, world_name, data, n_users=200, n_days=1095):
    wp = WorldParams(n_users=n_users, n_days=n_days, **WORLDS[world_name])
    w = simulate_world(wp, seed=seed)
    ship, a0 = shipped_values(world_name, data)
    X, y, off, mask = to_arrays(report_table(w, wp, data, seed), ship, n_users, n_days)
    first = w.groupby("user").first()
    pri = priors(world_name, a0)
    shape = (len(MONTHS), len(pri), n_users, len(OWN))
    est, lap, blk = (np.zeros(shape, np.float32) for _ in range(3))
    for i, m in enumerate(MONTHS):
        N = min(int(round(30.42 * m)), n_days)
        for j, (mu, sd) in enumerate(pri.values()):
            b, s1, s2 = map_fit(X[:, :N], y[:, :N], off[:, :N], mask[:, :N], mu, sd)
            est[i, j], lap[i, j], blk[i, j] = b[:, 1:], s1[:, 1:], s2[:, 1:]
    return dict(est=est, lap=lap, blk=blk, truth=first[TRUTH_COLS].to_numpy(np.float32),
                has_cycle=(first["cycle_type"] == "natural").to_numpy(),
                attacks_per_year=w.groupby("user").onset.sum().to_numpy() / (n_days / 365))


def _coefs(table, meta):
    t = fit_logit(table, model_columns("v2", False)).coef_table().loc[TRIGGER_COLS]
    return [dict(meta, effect=e, **r) for e, r in t.iterrows()]


GAP = {
    "skipped logging only": ObsParams(mnar_logging=True),
    "early treatment only": ObsParams(early_treatment=True),
    "both": ObsParams(early_treatment=True, mnar_logging=True),
    "both, every attack logged": ObsParams(early_treatment=True, mnar_logging=True,
                                           p_attack_logged_with_checkin=1.0,
                                           p_attack_logged_without_checkin=1.0),
    "both, nobody treats before pain": ObsParams(early_treatment=True, mnar_logging=True,
                                                 p_treat_if_prodrome=0.0, p_false_alarm_treat=0.0),
}


def gap_job(seed):
    wp = WorldParams()
    w = simulate_world(wp, seed=seed)
    rows = _coefs(build(w, "oracle", wp), dict(seed=seed, scenario="perfect data", method="-"))
    for sc, op in GAP.items():
        v2 = build(observe(w, op, seed=seed + 10_000), "v2", wp)
        rows += _coefs(label_variant(add_logging_weights(v2), "c"), dict(seed=seed, scenario=sc, method="weights"))
        rows += _coefs(label_variant(add_logging_offset(v2), "c"), dict(seed=seed, scenario=sc, method="offset"))
    return rows


def _lams(**kw):
    base = WorldParams().triggers
    return {k: (b, kw.get(k, l)) for k, (b, l) in base.items()}


LAMBDA_WORLDS = {
    "lambda right": _lams(),
    "true memory longer": _lams(letdown=0.3, awakenings=0.3, sleep_dev=0.15, alcohol=0.7, pressure_drop=0.7),
    "true memory shorter": _lams(letdown=0.8, awakenings=0.8, sleep_dev=0.6),
}


def stress_job(seed, train_days=240):
    rows, pred = [], []
    # (1) warning phase disturbs sleep and stress, with real and with zero effects
    zero = {k: ((0.0 if k in ("letdown", "awakenings", "sleep_dev") else b), l)
            for k, (b, l) in WorldParams().triggers.items()}
    for trig_name, trig in [("real effects", WorldParams().triggers), ("no true effect", zero)]:
        for dis in (False, True):
            wp = WorldParams(triggers=trig, prodrome_disturbs=dis)
            tab = build(simulate_world(wp, seed=seed), "oracle", wp)
            rows += _coefs(tab, dict(seed=seed, test="disturb", world=trig_name, on=dis))
    # (2) wrong lambda: the model always assumes the design doc's values
    for name, trig in LAMBDA_WORLDS.items():
        wp = WorldParams(triggers=trig)
        w = simulate_world(wp, seed=seed)
        for assumed, mp in [("doc lambda", WorldParams()), ("true lambda", wp)]:
            tab = build(w, "oracle", mp)
            rows += _coefs(tab, dict(seed=seed, test="lambda", world=name, on=assumed))
            for label, sym in [("with symptoms", True), ("triggers only", False)]:
                m = fit_logit(tab, model_columns("oracle", sym), tab["day"] < train_days)
                ev = tab[(tab.day >= train_days) & (tab.truth_eligible == 1) & tab.user.isin(m.users)].copy()
                ev["p"] = expit(m.predict_logit(ev))
                ev["base"] = ev.user.map(tab[(tab.day < train_days) & (tab.in_model == 1)].groupby("user").y.mean())
                s = score(ev, ["p"], "base").loc["p"]
                pred.append(dict(seed=seed, world=name, assumed=assumed, model=label, **s.to_dict()))
    return rows, pred


LAGGED = ["letdown", "awakenings", "sleep_dev"]          # triggers with some memory


def add_split_loads(table, wp):
    """Split each load into yesterday-evening's part and everything before it.

    Z[t] = lam*x[t] + (1-lam)*Z[t-1]. A warning phase can only disturb x[t] (the last
    day before the attack), so the older part Z[t-1] is a cleaner witness. Its own
    coefficient, on the scale of the full load, is an estimate the disturbance
    cannot fake (as long as the warning phase lasts a day or less).
    """
    t = table.copy()
    for k in LAGGED:
        lam = wp.triggers[k][1]
        old = t.groupby("user")["Z_" + k].shift(1)
        t["new_" + k] = t["Z_" + k] - (1 - lam) * old
        t["old_" + k] = (1 - lam) * old
    t.loc[t["old_letdown"].isna(), "in_model"] = 0
    return t


def fix_job(seed):
    """Can the trigger report be protected against a disturbing warning phase?"""
    rows = []
    zero = {k: ((0.0 if k in LAGGED else b), l) for k, (b, l) in WorldParams().triggers.items()}
    for trig_name, trig in [("real effects", WorldParams().triggers), ("no true effect", zero)]:
        for dis in (False, True):
            wp = WorldParams(triggers=trig, prodrome_disturbs=dis)
            tab = add_split_loads(build(simulate_world(wp, seed=seed), "oracle", wp), wp)
            base = model_columns("oracle", False)
            split = [c for c in base if c[2:] not in LAGGED] + [p + k for k in LAGGED for p in ("new_", "old_")]
            for method, cols, pre in [("current", base, "Z_"), ("adjust for symptoms", base + ["symptoms"], "Z_"),
                                      ("older days only", split, "old_")]:
                t = fit_logit(tab, cols).coef_table()
                rows += [dict(seed=seed, world=trig_name, disturbed=dis, method=method, effect=k, **t.loc[pre + k])
                         for k in LAGGED]
    return rows
