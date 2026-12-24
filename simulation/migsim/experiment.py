"""One full experiment for one random seed (simulation v2.1).

For a seed: build the true worlds, then for every scenario record the app data,
build the oracle / naive / v2 tables, fit the trigger effects, and score next-day
predictions on the held-out part of the year. ``run_experiment.py`` runs many
seeds and summarises them.
"""

from dataclasses import replace

import numpy as np
import pandas as pd

from .features import LABELS, build, d_bin_names, label_variant, passive_table
from .model import TRIGGER_COLS, add_logging_weights, expit, fit_logit, model_columns, score
from .observe import observe
from .params import SCENARIO_SPECS, WorldParams, scenario
from .world import simulate_world

EFFECTS = TRIGGER_COLS + ["symptoms"]
PASSIVE_COLS = ["cycle_next", "Z_pressure_drop"] + d_bin_names(False) + ["count30"]
RECENCY_COLS = d_bin_names(False) + ["count30"]


def _coef_rows(table, mode, pipeline, meta):
    """Trigger effects (model WITHOUT symptoms) + the symptom effect (full model).

    The trigger report must come from a model without symptoms: symptoms are an
    effect of the coming attack and can soak up part of the trigger effects.
    """
    trig = fit_logit(table, model_columns(mode, with_symptoms=False)).coef_table()
    full = fit_logit(table, model_columns(mode, with_symptoms=True)).coef_table()
    rows = [dict(meta, pipeline=pipeline, effect=e, **trig.loc[e].to_dict()) for e in TRIGGER_COLS]
    rows.append(dict(meta, pipeline=pipeline, effect="symptoms", **full.loc["symptoms"].to_dict()))
    return rows


def _predict(table, cols, ev, train_days, swap_symptoms=True):
    """Fit on training days, predict the scored rows. Returns probabilities."""
    m = fit_logit(table, cols, table["day"] < train_days)
    src = table[table["dup"] == 0] if "dup" in table else table
    rows = ev[["user", "day"]].merge(src, on=["user", "day"], how="left")
    if swap_symptoms and "symptoms" in cols:
        rows["symptoms"] = rows["symptoms_at_cutoff"]     # only what existed at cutoff
    pred = np.full(len(ev), np.nan)
    ok = ev["user"].isin(m.users).to_numpy()
    pred[ok] = expit(m.predict_logit(rows[ok]))
    return pred


def run_seed(seed, n_users=200, n_days=365, train_days=240, scenarios=None, labels=None):
    scenarios = scenarios or list(SCENARIO_SPECS)
    labels = labels or list(LABELS)
    base = WorldParams(n_users=n_users, n_days=n_days)
    worlds, oracles = {}, {}
    coef_rows, pred_rows, info_rows = [], [], []

    for sc in scenarios:
        wp, op = scenario(sc, base)
        kind = SCENARIO_SPECS[sc][0]
        if kind not in worlds:
            worlds[kind] = simulate_world(wp, seed=seed)
            oracles[kind] = build(worlds[kind], "oracle", wp)
            coef_rows += _coef_rows(oracles[kind], "oracle", "oracle", dict(seed=seed, world=kind, scenario="(oracle)"))
        obs = observe(worlds[kind], op, seed=seed + 10_000)
        naive = build(obs, "naive", wp)
        v2 = build(obs, "v2", wp)
        meta = dict(seed=seed, world=kind, scenario=sc)

        # ---- information about the recording problems --------------------------
        ponly = (obs["aborted_logged"] == 1) & (obs["pain_started_logged"] == 0)
        info_rows.append(dict(meta, checkin_rate=obs["checkin"].mean(),
                              ponly_days=int(ponly.sum()),
                              ponly_true_attack_share=float(obs.loc[ponly, "onset"].mean()) if ponly.any() else np.nan,
                              aborted_with_pain=int(((obs["aborted_logged"] == 1) & (obs["pain_started_logged"] == 1)).sum())))

        # ---- trigger effects over the whole year --------------------------------
        coef_rows += _coef_rows(naive, "naive", "naive", meta)
        v2w = add_logging_weights(v2)
        for L in labels:
            coef_rows += _coef_rows(label_variant(v2w, L), "v2", f"v2{L}", meta)

        # ---- next-day prediction, forward in time, EVERY risk day ---------------
        v2t = add_logging_weights(v2, v2["day"] < train_days)   # weights from training days
        ev = v2.loc[(v2["day"] >= train_days) & (v2["truth_eligible"] == 1),
                    ["user", "day", "truth_y", "checkin_today"]].reset_index(drop=True)
        pas = passive_table(v2)
        train_pas = pas[pas["day"] < train_days]
        rate = train_pas[train_pas["in_model"] == 1].groupby("user")["y"].mean().clip(0.005, 0.9)
        ev["p_base_rate"] = ev["user"].map(rate).fillna(rate.mean())
        ev["p_recency"] = _predict(pas, RECENCY_COLS, ev, train_days)
        ev["p_passive"] = _predict(pas, PASSIVE_COLS, ev, train_days)
        ev["p_naive"] = _predict(naive, model_columns("naive", True), ev, train_days)
        ev["p_oracle"] = _predict(oracles[kind], model_columns("oracle", True), ev, train_days, swap_symptoms=False)
        skipped = ev["checkin_today"].to_numpy() == 0
        for L in labels:
            p = _predict(label_variant(v2t, L), model_columns("v2", True), ev, train_days)
            ev[f"p_v2{L}"] = p
            ev[f"p_v2{L}_hybrid"] = np.where(skipped, ev["p_passive"], p)
        ev = ev.dropna()
        models = [c for c in ev.columns if c.startswith("p_")]
        subsets = {"all days": ev, "check-in days": ev[ev["checkin_today"] == 1],
                   "skipped days": ev[ev["checkin_today"] == 0]}
        for name, sub in subsets.items():
            if len(sub) == 0 or sub["truth_y"].sum() == 0:
                continue
            s = score(sub, models, "p_base_rate")
            s["true_rate"] = float(sub["truth_y"].mean())
            for model, r in s.iterrows():
                pred_rows.append(dict(meta, subset=name, model=model[2:], **r.to_dict()))
    return coef_rows, pred_rows, info_rows


def true_values(p: WorldParams | None = None) -> dict:
    p = p or WorldParams()
    t = {"Z_" + k: b for k, (b, _) in p.triggers.items()}
    t["drop_x_poor_sleep"] = p.beta_drop_x_poor_sleep
    t["cycle_next"] = p.gamma_cycle
    return t
