"""Stage 3 simulation runs (saves raw results; summarise_stage3.py makes the tables).

    python run_stage3.py phone  --seeds 10 --out results/stage3
    python run_stage3.py gap    --seeds 40 --out results/stage3
    python run_stage3.py stress --seeds 20 --out results/stage3
    python run_stage3.py fix    --seeds 20 --out results/stage3
"""
import argparse
import os
os.environ.setdefault("OMP_NUM_THREADS", "1")
os.environ.setdefault("OPENBLAS_NUM_THREADS", "1")
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

import numpy as np
import pandas as pd

from migsim import stage3 as s3


def _phone(a):
    return a, s3.phone_job(*a)


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("job", choices=["phone", "gap", "stress", "fix"])
    ap.add_argument("--seeds", type=int, default=10)
    ap.add_argument("--workers", type=int, default=2)
    ap.add_argument("--out", default="results/stage3")
    ap.add_argument("--raw", default="/tmp/stage3_raw", help="folder for the large phone arrays")
    a = ap.parse_args()
    out = Path(a.out)
    out.mkdir(parents=True, exist_ok=True)
    with ProcessPoolExecutor(a.workers) as ex:
        if a.job == "phone":
            raw = Path(a.raw)
            raw.mkdir(parents=True, exist_ok=True)
            jobs = [(s, w, d) for w, d in [("shared", "perfect"), ("shared", "messy"), ("personal", "perfect"),
                                          ("personal", "messy"), ("personal+spells", "perfect")]
                    for s in range(a.seeds)]
            for (s, w, d), r in ex.map(_phone, jobs):
                np.savez_compressed(raw / f"{w}__{d}__{s}.npz", **r)
                print("done", w, d, s, flush=True)
        elif a.job == "gap":
            rows = [r for x in ex.map(s3.gap_job, range(a.seeds)) for r in x]
            pd.DataFrame(rows).to_csv(out / "gap_by_seed.csv", index=False)
        elif a.job == "fix":
            rows = [r for x in ex.map(s3.fix_job, range(a.seeds)) for r in x]
            pd.DataFrame(rows).to_csv(out / "fix_by_seed.csv", index=False)
        else:
            res = list(ex.map(s3.stress_job, range(a.seeds)))
            pd.DataFrame([r for x in res for r in x[0]]).to_csv(out / "stress_coefficients_by_seed.csv", index=False)
            pd.DataFrame([r for x in res for r in x[1]]).to_csv(out / "stress_prediction_by_seed.csv", index=False)
