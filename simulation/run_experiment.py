"""Simulation v2.1: test the data rules over many random seeds.

Usage:
    python run_experiment.py                  # 20 seeds x 200 people x 1 year
    python run_experiment.py --seeds 4        # quicker look
    python run_experiment.py --workers 1      # if memory is tight

Writes to results/:
    coefficients_by_seed.csv   every fitted effect, per seed / scenario / pipeline
    predictions_by_seed.csv    per-person AUC, Brier skill, calibration per seed
    info_by_seed.csv           check-in rate, false-alarm counts per seed
    summary.md                 the aggregated tables (read this first)
    c1_labelling.png           the four C-1 labelling options vs false-alarm rate
"""

import argparse
from multiprocessing import Pool
from pathlib import Path

import numpy as np
import pandas as pd

from migsim.experiment import EFFECTS, run_seed, true_values
from migsim.features import LABELS
from migsim.params import SCENARIO_SPECS, SCENARIOS

NAMES = {"Z_letdown": "Stress let-down", "Z_awakenings": "Night awakenings",
         "Z_sleep_dev": "Sleep deviation", "Z_alcohol": "Alcohol",
         "Z_pressure_drop": "Pressure drop", "drop_x_poor_sleep": "Drop x poor sleep",
         "cycle_next": "Menstrual window", "symptoms": "Premonitory symptoms"}
TRIGGERS_ONLY = [e for e in EFFECTS if e != "symptoms"]


def _job(args):
    return run_seed(*args)


def aggregate_coefs(coefs: pd.DataFrame):
    """Bias and 90%-interval coverage against the oracle's average (the target).

    The target for each effect is the oracle's estimate averaged over all seeds:
    what this working model recovers from perfect data. Comparing with it (not the
    raw truth) removes the parts no recording rule can fix, such as the noise in
    estimating "usual sleep".
    """
    truth = true_values()
    orc = coefs[coefs["pipeline"] == "oracle"]
    target = orc.groupby(["world", "effect"])["estimate"].mean()
    rows = []
    for (sc, world, pl, eff), g in coefs.groupby(["scenario", "world", "pipeline", "effect"]):
        tgt = target.loc[(world, eff)]
        tr = truth.get(eff, np.nan)
        rows.append(dict(scenario=sc, world=world, pipeline=pl, effect=eff,
                         mean=g["estimate"].mean(), sd=g["estimate"].std(), target=tgt,
                         bias=g["estimate"].mean() - tgt,
                         rmse=np.sqrt(((g["estimate"] - tgt) ** 2).mean()),
                         cover_target=((g["lo90"] <= tgt) & (tgt <= g["hi90"])).mean(),
                         cover_truth=((g["lo90"] <= tr) & (tr <= g["hi90"])).mean() if tr == tr else np.nan,
                         truth=tr, n_seeds=len(g)))
    return pd.DataFrame(rows)


def aggregate_preds(preds: pd.DataFrame):
    cols = ["median_auc", "median_bss", "calib_ratio", "true_rate"]
    g = preds.groupby(["scenario", "subset", "model"])[cols]
    out = g.mean().add_suffix("_mean").join(g.std().add_suffix("_sd"))
    return out.reset_index()


def plot_labelling(agg: pd.DataFrame, preds_agg: pd.DataFrame, path: Path):
    import matplotlib
    matplotlib.use("Agg")
    import matplotlib.pyplot as plt

    fa = {"early_fa05": 5, "early_fa15": 15, "early_fa25": 25}
    shade = {"a": "#9aa0a6", "b": "#5f6368", "c": "#1a73e8", "d": "#7baaf7"}
    marks = {"a": "o", "b": "s", "c": "D", "d": "^"}
    fig, axes = plt.subplots(1, 3, figsize=(11, 3.6))
    panels = [("symptoms", "Symptom effect (log-odds)"), ("cycle_next", "Menstrual-window effect"),
              ("calib", "Predicted / true attacks, all days")]
    for ax, (key, title) in zip(axes, panels):
        for L in LABELS:
            xs, ys = [], []
            for sc, x in fa.items():
                if key == "calib":
                    r = preds_agg[(preds_agg.scenario == sc) & (preds_agg.subset == "all days")
                                  & (preds_agg.model == f"v2{L}")]
                    y = r["calib_ratio_mean"].iloc[0]
                else:
                    y = agg[(agg.scenario == sc) & (agg.pipeline == f"v2{L}") & (agg.effect == key)]["mean"].iloc[0]
                xs.append(x)
                ys.append(y)
            ax.plot(xs, ys, marker=marks[L], color=shade[L], label=f"({L})")
        if key == "calib":
            ref = preds_agg[(preds_agg.scenario == "early_fa15") & (preds_agg.subset == "all days")
                            & (preds_agg.model == "oracle")]["calib_ratio_mean"].iloc[0]
        else:
            ref = agg[(agg.pipeline == "oracle") & (agg.effect == key) & (agg.world == "base")]["target"].iloc[0]
        ax.axhline(ref, color="black", lw=1.2, ls="--")
        ax.text(25.4, ref, "oracle", va="center", fontsize=8)
        ax.set_xticks([5, 15, 25], ["5%", "15%", "25%"])
        ax.set_xlabel("False-alarm treatment rate")
        ax.set_title(title, fontsize=10)
        ax.spines[["top", "right"]].set_visible(False)
    axes[0].legend(frameon=False, fontsize=8, title="C-1 option", title_fontsize=8)
    fig.suptitle("C-1 labelling options, mean of all seeds (a = attack, b = no attack, "
                 "c = left out, d = half weight)", fontsize=10)
    fig.tight_layout()
    fig.savefig(path, dpi=150)


def fmt_pm(m, s, nd=2):
    return f"{m:.{nd}f} \u00b1 {s:.{nd}f}"


def write_summary(agg, pagg, info, args, path: Path):
    L = []
    L.append("# Simulation v2.1 results\n")
    L.append(f"{args.seeds} seeds \u00d7 {args.users} simulated people \u00d7 {args.days} days. "
             f"Prediction: trained on days < {args.train_days}, scored on the rest, on EVERY risk day. "
             "Numbers are means over seeds; \u00b1 is the spread (sd) between seeds.\n")

    L.append("## 1. Are the 90% intervals honest? (oracle, perfect data)\n")
    L.append("Share of seeds whose 90% interval covers the oracle's own average. About 0.90 is honest.\n")
    L.append("| Effect | Base world | Hidden-spell world |\n|---|---|---|")
    orc = agg[agg.pipeline == "oracle"]
    for e in EFFECTS:
        b = orc[(orc.effect == e) & (orc.world == "base")]["cover_target"]
        s = orc[(orc.effect == e) & (orc.world == "spells")]["cover_target"]
        L.append(f"| {NAMES[e]} | {b.iloc[0]:.2f} | {s.iloc[0] if len(s) else float('nan'):.2f} |")
    L.append("")

    L.append("## 2. C-1: how to label prodrome-only early treatment\n")
    L.append("| False-alarm rate | Share of prodrome-only treatments that were real attacks |\n|---|---|")
    for sc in ["early_fa05", "early_fa15", "early_fa25"]:
        L.append(f"| {sc[-2:]}% | {info.loc[sc, 'ponly_true_attack_share']:.2f} |")
    L.append("")
    L.append("Bias = mean estimate \u2212 oracle target. 'Mean |bias|, triggers' averages the 7 trigger effects.\n")
    L.append("| Scenario | Option | Symptom bias | Menstrual-window bias | Mean \\|bias\\|, triggers | Trigger coverage | Calibration (all days) | Brier skill (all days) |")
    L.append("|---|---|---|---|---|---|---|---|")
    for sc in ["early_fa05", "early_fa15", "early_fa25", "all"]:
        for lab in LABELS:
            pl = f"v2{lab}"
            a = agg[(agg.scenario == sc) & (agg.pipeline == pl)].set_index("effect")
            p = pagg[(pagg.scenario == sc) & (pagg.subset == "all days") & (pagg.model == pl)].iloc[0]
            L.append(f"| {sc} | ({lab}) | {a.loc['symptoms','bias']:+.2f} | {a.loc['cycle_next','bias']:+.2f} | "
                     f"{a.loc[TRIGGERS_ONLY,'bias'].abs().mean():.3f} | {a.loc[TRIGGERS_ONLY,'cover_target'].mean():.2f} | "
                     f"{fmt_pm(p.calib_ratio_mean, p.calib_ratio_sd)} | {fmt_pm(p.median_bss_mean, p.median_bss_sd, 3)} |")
        o = pagg[(pagg.scenario == sc) & (pagg.subset == "all days") & (pagg.model == "oracle")].iloc[0]
        L.append(f"| {sc} | oracle | 0 | 0 | 0 | \u2013 | {fmt_pm(o.calib_ratio_mean, o.calib_ratio_sd)} | {fmt_pm(o.median_bss_mean, o.median_bss_sd, 3)} |")
    L.append("")

    L.append("## 3. Trigger effects by scenario (mean estimate; bias vs oracle target; 90% coverage of target)\n")
    for sc in SCENARIOS:
        L.append(f"### {sc}\n")
        L.append("| Effect | Truth | Oracle target | Naive | v2 (c) | v2 (d) |\n|---|---|---|---|---|---|")
        a = agg[agg.scenario == sc]
        for e in EFFECTS:
            cells = []
            for pl in ["naive", "v2c", "v2d"]:
                r = a[(a.pipeline == pl) & (a.effect == e)].iloc[0]
                cells.append(f"{r['mean']:.2f} ({r.bias:+.2f}; {r.cover_target:.2f})")
            r0 = a[a.effect == e].iloc[0]
            tv = f"{r0.truth:.2f}" if r0.truth == r0.truth else "\u2013"
            L.append(f"| {NAMES[e]} | {tv} | {r0.target:.2f} | " + " | ".join(cells) + " |")
        L.append("")

    L.append("## 4. Prediction on every day, check-in days and skipped days\n")
    L.append("Median per-person AUC / Brier skill vs base rate / calibration (predicted \u00f7 true). Means over seeds.\n")
    show = ["base_rate", "recency", "passive", "naive", "v2c", "v2d", "v2d_hybrid", "oracle"]
    for sc in SCENARIOS:
        L.append(f"### {sc} (check-in rate {info.loc[sc, 'checkin_rate']:.0%})\n")
        L.append("| Model | All days | Check-in days | Skipped days |\n|---|---|---|---|")
        for m in show:
            cells = []
            for sub in ["all days", "check-in days", "skipped days"]:
                r = pagg[(pagg.scenario == sc) & (pagg.subset == sub) & (pagg.model == m)]
                cells.append("\u2013" if r.empty else
                             f"{r.median_auc_mean.iloc[0]:.3f} / {r.median_bss_mean.iloc[0]:.3f} / {r.calib_ratio_mean.iloc[0]:.2f}")
            L.append(f"| {m} | " + " | ".join(cells) + " |")
        L.append("")
    path.write_text("\n".join(L) + "\n")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--seeds", type=int, default=20)
    ap.add_argument("--users", type=int, default=200)
    ap.add_argument("--days", type=int, default=365)
    ap.add_argument("--train-days", type=int, default=240)
    ap.add_argument("--workers", type=int, default=2)
    ap.add_argument("--out", default="results")
    ap.add_argument("--summarise-only", action="store_true",
                    help="rebuild summary.md and the plot from the saved *_by_seed.csv files")
    args = ap.parse_args()

    out = Path(args.out)
    out.mkdir(exist_ok=True)
    if args.summarise_only:
        summarise(pd.read_csv(out / "coefficients_by_seed.csv"), pd.read_csv(out / "predictions_by_seed.csv"),
                  pd.read_csv(out / "info_by_seed.csv"), args, out)
        return
    jobs = [(s, args.users, args.days, args.train_days) for s in range(args.seeds)]
    coef_rows, pred_rows, info_rows = [], [], []
    with Pool(args.workers) as pool:
        for i, (c, p, inf) in enumerate(pool.imap_unordered(_job, jobs), 1):
            coef_rows += c
            pred_rows += p
            info_rows += inf
            print(f"seed done ({i}/{args.seeds})", flush=True)

    coefs, preds, info = pd.DataFrame(coef_rows), pd.DataFrame(pred_rows), pd.DataFrame(info_rows)
    coefs.to_csv(out / "coefficients_by_seed.csv", index=False)
    preds.to_csv(out / "predictions_by_seed.csv", index=False)
    info.to_csv(out / "info_by_seed.csv", index=False)
    summarise(coefs, preds, info, args, out)


def summarise(coefs, preds, info, args, out):
    args.seeds = coefs["seed"].nunique()
    agg = aggregate_coefs(coefs)
    pagg = aggregate_preds(preds)
    info_mean = info.drop(columns=["seed", "world"]).groupby("scenario").mean()
    agg.to_csv(out / "coefficients_summary.csv", index=False)
    pagg.to_csv(out / "predictions_summary.csv", index=False)
    write_summary(agg, pagg, info_mean, args, out / "summary.md")
    plot_labelling(agg, pagg, out / "c1_labelling.png")
    print((out / "summary.md").read_text())


if __name__ == "__main__":
    main()
