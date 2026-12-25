"""Turn the raw phone runs into tables: waiting time, false findings, coverage.

    python summarise_stage3.py --raw /tmp/stage3_raw --out results/stage3
"""
import argparse
from pathlib import Path

import numpy as np
import pandas as pd

from migsim.phone import OWN

Z90, Z80 = 1.6449, 0.8416
PRIORS = ["neutral", "doc", "pilot"]
ROPE = 0.15                                    # design doc rule, per raw unit of load
# "Typical trigger day" in units of the load: a 3-point stress drop, 2 extra
# awakenings, sleep 2 hours off, a drink, a pressure drop, a day in the window.
TYPICAL = np.array([0.5 * 3, 0.5 * 2, 0.3 * 2, 1.0, 1.0, 1.0])
BIG = np.log(1.5)                              # "changes your odds by less than 1.5 times"


def load(raw, world, data):
    f = sorted(Path(raw).glob(f"{world}__{data}__*.npz"))
    r = [dict(np.load(x)) for x in f]
    out = {k: np.concatenate([x[k] for x in r], axis=2) for k in ("est", "lap", "blk")}
    out.update({k: np.concatenate([x[k] for x in r]) for k in ("truth", "has_cycle", "attacks_per_year")})
    ok = np.ones(out["truth"].shape, bool)
    ok[:, 5] = out["has_cycle"]
    out["ok"] = ok
    return out


def first_month(flag):
    """flag: (months, people[, effects]) -> first month it is true (inf if never)."""
    return np.where(flag.any(0), flag.argmax(0) + 1.0, np.inf)


def claims(d, j, sd="lap"):
    est, s = d["est"][:, j], d[sd][:, j]
    ok = d["ok"][None]
    lo, hi = est - Z90 * s, est + Z90 * s
    return dict(linked=(lo > 0) & ok, hint=(est - Z80 * s > 0) & ok,
                no_link=(lo > -ROPE) & (hi < ROPE) & ok,
                no_big=(lo * TYPICAL > -BIG) & (hi * TYPICAL < BIG) & ok)


def waiting_table(raw, sets):
    rows = []
    for world, data in sets:
        d = load(raw, world, data)
        real, none = (d["truth"] > 0) & d["ok"], (d["truth"] == 0) & d["ok"]
        for j, prior in enumerate(PRIORS):
            for sd in ("lap", "blk"):
                c = claims(d, j, sd)
                for rule, flag in c.items():
                    fm = first_month(flag)                        # per person and effect
                    who = first_month(flag.any(2))
                    for m in (1, 3, 6, 12, 24, 36):
                        by = fm <= m
                        right = real if rule in ("linked", "hint") else (
                            (np.abs(d["truth"]) < ROPE) if rule == "no_link" else (np.abs(d["truth"]) * TYPICAL < BIG)) & d["ok"]
                        wrong = d["ok"] & ~right
                        rows.append(dict(world=world, data=data, prior=prior, interval=sd, rule=rule, month=m,
                                         people_with_any=(who <= m).mean(),
                                         findings_per_person=by.sum() / len(by),
                                         share_wrong=(by & wrong).sum() / max(by.sum(), 1),
                                         people_with_a_wrong_one=(by & wrong).any(1).mean(),
                                         found_of_right=(by & right).sum() / max(right.sum(), 1)))
    return pd.DataFrame(rows)


def effect_table(raw, world, data):
    d = load(raw, world, data)
    real = (d["truth"] > 0) & d["ok"]
    rows = []
    for j, prior in enumerate(PRIORS):
        fm = first_month(claims(d, j)["linked"])
        for k, e in enumerate(OWN):
            r = real[:, k]
            rows.append(dict(world=world, data=data, prior=prior, effect=e,
                             **{f"found_by_{m}": (fm[r, k] <= m).mean() for m in (6, 12, 24, 36)},
                             sd_12=np.median(d["lap"][11, j][d["ok"][:, k], k]),
                             sd_36=np.median(d["lap"][35, j][d["ok"][:, k], k])))
    return pd.DataFrame(rows)


def coverage_table(raw, sets):
    rows = []
    for world, data in sets:
        d = load(raw, world, data)
        for j, prior in enumerate(PRIORS):
            for m in (3, 12, 36):
                e = np.abs(d["est"][m - 1, j] - d["truth"])
                rows.append(dict(world=world, data=data, prior=prior, month=m,
                                 laplace=(e <= Z90 * d["lap"][m - 1, j])[d["ok"]].mean(),
                                 block=(e <= Z90 * d["blk"][m - 1, j])[d["ok"]].mean(),
                                 width_ratio=np.median((d["blk"][m - 1, j] / d["lap"][m - 1, j])[d["ok"]])))
    return pd.DataFrame(rows)


SETS = [("shared", "perfect"), ("shared", "messy"), ("personal", "perfect"), ("personal", "messy"),
        ("personal+spells", "perfect")]

if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--raw", default="/tmp/stage3_raw")
    ap.add_argument("--out", default="results/stage3")
    a = ap.parse_args()
    out = Path(a.out)
    waiting_table(a.raw, SETS).round(4).to_csv(out / "phone_waiting.csv", index=False)
    pd.concat([effect_table(a.raw, w, d) for w, d in SETS]).round(4).to_csv(out / "phone_by_trigger.csv", index=False)
    coverage_table(a.raw, SETS).round(4).to_csv(out / "phone_coverage.csv", index=False)
