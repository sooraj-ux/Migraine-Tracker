"""Design doc v2, section 6: does the naive model get fooled, and do the v2 rules fix it?

Usage:
    python run_experiment.py                 # 200 people x 1 year, all scenarios
    python run_experiment.py --users 60      # quicker

Writes to results/:
    coefficients.csv     every fitted trigger effect, per scenario and pipeline
    prediction.csv       per-person AUC / Brier Skill Score, per scenario
    coefficients_all.png truth vs oracle vs naive vs v2, everything switched on
    summary.md           the tables in readable form
"""

import argparse
from pathlib import Path

import numpy as np
import pandas as pd

from migsim.features import build
from migsim.model import (TRIGGER_COLS, add_logging_weights, expit, fit_logit, model_columns,
                          per_person_scores)
from migsim.observe import observe
from migsim.params import SCENARIOS, ObsParams, WorldParams
from migsim.world import simulate_world

KEY_EFFECTS = TRIGGER_COLS + ["symptoms"]


def true_values(p: WorldParams) -> dict:
    t = {"Z_" + k: b for k, (b, _) in p.triggers.items()}
    t["drop_x_poor_sleep"] = p.beta_drop_x_poor_sleep
    t["cycle_next"] = p.gamma_cycle
    return t


def coefficient_rows(tables, scenario):
    """Trigger effects without symptoms, plus the symptom effect from the full model.

    Why two fits: symptoms are *caused by* the coming attack. Putting them in the
    same regression as the triggers soaks up part of the triggers' effect, so the
    trigger report must come from a model without symptoms (see summary.md).
    """
    rows = []
    for mode, tab in tables.items():
        trig = fit_logit(tab, model_columns(mode, with_symptoms=False)).coef_table()
        full = fit_logit(tab, model_columns(mode, with_symptoms=True)).coef_table()
        for name in TRIGGER_COLS:
            rows.append(dict(scenario=scenario, pipeline=mode, effect=name,
                             **trig.loc[name].to_dict()))
        rows.append(dict(scenario=scenario, pipeline=mode, effect="symptoms",
                         **full.loc["symptoms"].to_dict()))
        rows.append(dict(scenario=scenario, pipeline=mode, effect="Z_letdown|with_symptoms",
                         **full.loc["Z_letdown"].to_dict()))
    return rows


def prediction_rows(tables, scenario, train_days):
    """Forward-in-time scoring against the TRUE outcome (aborted attacks included).

    Every model is fed only what existed at the evening cutoff: back-filled
    symptoms are swapped for the count that had been entered by then. The one
    exception, ``p_naive_leaky``, shows what you'd wrongly conclude if you let the
    back-filled entries into the test set.
    """
    v2, naive, oracle = tables["v2"], tables["naive"], tables["oracle"]
    v2 = add_logging_weights(v2, v2["day"] < train_days)   # weights from training days only

    # Score real risk days on which the person checked in (every model has data).
    ev_mask = (v2["day"] >= train_days) & (v2["truth_eligible"] == 1) & (v2["checkin_today"] == 1)
    ev = v2.loc[ev_mask, ["user", "day", "truth_y"]].copy()

    def add(name, table, cols, leak_free=True):
        m = fit_logit(table, cols, table["day"] < train_days)
        rows = ev[["user", "day"]].merge(table, on=["user", "day"], how="left")
        if leak_free and "symptoms" in cols:
            rows["symptoms"] = rows["symptoms_at_cutoff"]
        ok = ev["user"].isin(m.users).to_numpy()
        pred = np.full(len(ev), np.nan)
        pred[ok] = expit(m.predict_logit(rows[ok]))
        ev[name] = pred

    add("p_base_rate", v2, model_columns("v2", False, base_only=True))
    add("p_recency", v2, model_columns("v2", False, recency_only=True))
    add("p_naive", naive, model_columns("naive", True))
    add("p_naive_leaky", naive, model_columns("naive", True), leak_free=False)
    add("p_v2", v2, model_columns("v2", True))
    add("p_oracle", oracle, model_columns("oracle", True))
    ev = ev.dropna()
    models = ["p_base_rate", "p_recency", "p_naive", "p_naive_leaky", "p_v2", "p_oracle"]
    scores = per_person_scores(ev, models, base_col="p_base_rate")
    scores["mean_pred"] = pd.Series({c: float(ev[c].mean()) for c in models})
    scores["true_rate"] = float(ev["truth_y"].mean())
    scores.insert(0, "scenario", scenario)
    return scores.reset_index(names="model")


def plot_coefficients(coefs: pd.DataFrame, truth: dict, path: Path):
    import matplotlib
    matplotlib.use("Agg")
    import matplotlib.pyplot as plt

    sub = coefs[coefs["scenario"] == "all"]
    effects = KEY_EFFECTS
    labels = {"Z_letdown": "stress let-down", "Z_awakenings": "night awakenings",
              "Z_sleep_dev": "sleep deviation", "Z_alcohol": "alcohol",
              "Z_pressure_drop": "pressure drop", "drop_x_poor_sleep": "drop x poor sleep",
              "cycle_next": "menstrual window", "symptoms": "premonitory symptoms"}
    style = {"oracle": ("#4a4a4a", "o"), "naive": ("#c8553d", "s"), "v2": ("#2a7f62", "D")}
    fig, ax = plt.subplots(figsize=(7.5, 5.8))
    for j, (mode, (col, mk)) in enumerate(style.items()):
        s = sub[sub["pipeline"] == mode].set_index("effect").loc[effects]
        yy = np.arange(len(effects)) + (j - 1) * 0.22
        ax.errorbar(s["estimate"], yy, xerr=[s["estimate"] - s["lo90"], s["hi90"] - s["estimate"]],
                    fmt=mk, color=col, ms=5, capsize=2, lw=1, label=mode)
    for i, e in enumerate(effects):
        if e in truth:
            ax.plot([truth[e]] * 2, [i - 0.4, i + 0.4], color="black", lw=2)
    ax.axvline(0, color="#bbbbbb", lw=0.8)
    ax.set_yticks(range(len(effects)), [labels[e] for e in effects])
    ax.invert_yaxis()
    ax.set_xlabel("log-odds effect on tomorrow's attack (90% CI)   |  black bar = truth")
    ax.set_title("All three recording problems switched on\n"
                 "(symptoms have no true slope; the oracle is the target)", fontsize=10)
    ax.legend(loc="upper center", bbox_to_anchor=(0.5, -0.12), ncol=3, frameon=False)
    fig.tight_layout()
    fig.savefig(path, dpi=150)


def write_summary(coefs, preds, truth, path: Path, args):
    lines = [f"# Simulation results\n",
             f"{args.users} simulated people x {args.days} days, seed {args.seed}. "
             f"Trained on days < {args.train_days}, tested on the rest.\n",
             "## Trigger effects (log-odds), estimate [90% CI]\n"]
    for sc in SCENARIOS:
        sub = coefs[coefs["scenario"] == sc]
        lines.append(f"### Scenario: {sc}\n")
        lines.append("| effect | truth | oracle | naive | v2 |\n|---|---|---|---|---|")
        for e in KEY_EFFECTS + ["Z_letdown|with_symptoms"]:
            cells = []
            for mode in ["oracle", "naive", "v2"]:
                r = sub[(sub["pipeline"] == mode) & (sub["effect"] == e)].iloc[0]
                cells.append(f"{r.estimate:+.2f} [{r.lo90:+.2f}, {r.hi90:+.2f}]")
            tv = f"{truth[e]:+.2f}" if e in truth else "-"
            lines.append(f"| {e} | {tv} | " + " | ".join(cells) + " |")
        lines.append("")
    lines.append("## Prediction (per person, forward in time, scored against the true outcome)\n")
    lines.append(preds.to_markdown(index=False, floatfmt=".3f"))
    path.write_text("\n".join(lines) + "\n")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--users", type=int, default=200)
    ap.add_argument("--days", type=int, default=365)
    ap.add_argument("--train-days", type=int, default=240)
    ap.add_argument("--seed", type=int, default=0)
    ap.add_argument("--scenarios", nargs="*", default=SCENARIOS)
    ap.add_argument("--out", default="results")
    args = ap.parse_args()

    out = Path(args.out)
    out.mkdir(exist_ok=True)
    wp = WorldParams(n_users=args.users, n_days=args.days)
    truth = true_values(wp)
    world = simulate_world(wp, seed=args.seed)
    print(f"world: {world.onset.sum()} attacks, "
          f"{world.onset.sum() / args.users / (args.days / 30.4):.1f} per person-month")

    coef_rows, pred_frames = [], []
    for sc in args.scenarios:
        obs = observe(world, ObsParams.scenario(sc), seed=args.seed + 1)
        tables = {m: build(obs, m, wp) for m in ("oracle", "naive", "v2")}
        coef_rows += coefficient_rows({**tables, "v2": add_logging_weights(tables["v2"])}, sc)
        pred_frames.append(prediction_rows(tables, sc, args.train_days))
        print(f"done: {sc}  (check-in rate {obs.checkin.mean():.0%})")

    coefs = pd.DataFrame(coef_rows)
    preds = pd.concat(pred_frames, ignore_index=True)
    coefs.to_csv(out / "coefficients.csv", index=False)
    preds.to_csv(out / "prediction.csv", index=False)
    if "all" in args.scenarios:
        plot_coefficients(coefs, truth, out / "coefficients_all.png")
    if set(args.scenarios) == set(SCENARIOS):
        write_summary(coefs, preds, truth, out / "summary.md", args)

    with pd.option_context("display.width", 160, "display.max_columns", 20):
        piv = coefs[coefs.effect.isin(KEY_EFFECTS)].pivot_table(
            index=["scenario", "effect"], columns="pipeline", values="estimate", sort=False)
        piv["truth"] = [truth.get(e, np.nan) for _, e in piv.index]
        print(piv.round(2))
        print(preds.round(3))


if __name__ == "__main__":
    main()
