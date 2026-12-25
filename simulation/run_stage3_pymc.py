"""Hierarchical Bayesian model (PyMC, sampled with nutpie). Needs: pymc, nutpie.

    python run_stage3_pymc.py --seeds 10 --data messy --out results/stage3

Every person has their own baseline, five trigger slopes and cycle slope, drawn from
a population with unknown mean and spread. Picture 200 springs of different
stiffness from one factory: each is measured poorly on its own, but together they
tell us the factory's average and spread, which then steadies each single estimate.

Also samples the exact posterior of the PHONE model (fixed shipped priors), to
check the phone's quick MAP approximation.
"""
import argparse
import time
from pathlib import Path

import numpy as np
import nutpie
import pandas as pd
import pymc as pm
import pytensor.tensor as pt

from migsim import stage3 as s3
from migsim.params import WorldParams
from migsim.phone import OWN, SHIPPED, map_fit, to_arrays
from migsim.world import simulate_world


def sample(model, seed, draws=2500, tune=1000):
    c = nutpie.compile_pymc_model(model)
    return nutpie.sample(c, draws=draws, tune=tune, chains=2, cores=2, seed=seed,
                         progress_bar=False, target_accept=0.9)


def diagnostics(tr, names):
    import arviz as az
    s = az.summary(tr, var_names=names, round_to="none")
    div = int(np.asarray(tr.sample_stats["diverging"]).sum())
    return float(s["r_hat"].max()), float(s["ess_bulk"].min()), div


def hierarchical(t, a0, seed):
    users, u = np.unique(t["user"], return_inverse=True)
    X, S, y = t[OWN].to_numpy(float), t[SHIPPED].to_numpy(float), t["y"].to_numpy(int)
    off = t["offset"].to_numpy(float) if "offset" in t else np.zeros(len(t))
    with pm.Model() as model:
        mu = pm.Normal("mu", 0.5 * s3.POP, 0.5, shape=6)          # design doc 3.3
        tau = pm.HalfNormal("tau", 0.4, shape=6)
        a = pm.Normal("a", -2.5, 1.0)
        sa = pm.HalfNormal("sa", 0.7)
        za = pm.Normal("za", 0, 1, shape=len(users))
        z = pm.Normal("z", 0, 1, shape=(len(users), 6))
        g = pm.Normal("g", 0, 1, shape=len(SHIPPED))
        beta = pm.Deterministic("beta", mu + tau * z)
        eta = off + a + sa * za[u] + (beta[u] * X).sum(1) + pt.dot(S, g)
        pm.Bernoulli("y", logit_p=eta, observed=y)
    return users, sample(model, seed)


def phone_exact(t, ship, mu, sd, seed):
    users, u = np.unique(t["user"], return_inverse=True)
    X = np.c_[np.ones(len(t)), t[OWN].to_numpy(float)]
    off = t[SHIPPED].to_numpy(float) @ ship[SHIPPED].to_numpy()
    off = off + (t["offset"].to_numpy(float) if "offset" in t else 0)
    with pm.Model() as model:
        z = pm.Normal("z", 0, 1, shape=(len(users), 7))
        beta = pm.Deterministic("beta", mu + sd * z)
        pm.Bernoulli("y", logit_p=off + (beta[u] * X).sum(1), observed=t["y"].to_numpy(int))
    return users, sample(model, seed, draws=1000, tune=500)


def summarise(draws):                                  # draws: (sample, ...)
    q = np.quantile(draws, [0.05, 0.95], axis=0)
    return draws.mean(0), draws.std(0), q[0], q[1], (draws > 0).mean(0)


def flat(tr, name):
    v = np.asarray(tr.posterior[name])
    return v.reshape(-1, *v.shape[2:])


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--seeds", type=int, default=10)
    ap.add_argument("--first", type=int, default=0)
    ap.add_argument("--data", choices=["perfect", "messy"], default="messy")
    ap.add_argument("--world", default="personal")
    ap.add_argument("--exact", type=int, default=0, help="seeds on which to check the phone model")
    ap.add_argument("--out", default="results/stage3")
    a = ap.parse_args()
    out = Path(a.out)
    out.mkdir(parents=True, exist_ok=True)
    tag = f"{a.world}_{a.data}"
    pop, ppl, diag, ex = [], [], [], []
    ship, a0 = s3.shipped_values(a.world, a.data)
    for seed in range(a.first, a.first + a.seeds):
        t0 = time.time()
        wp = WorldParams(**s3.WORLDS[a.world])
        w = simulate_world(wp, seed=seed)
        tab = s3.report_table(w, wp, a.data, seed)
        t = tab[tab["in_model"] == 1].reset_index(drop=True)
        first = w.groupby("user").first()
        truth, cyc = first[s3.TRUTH_COLS].to_numpy(), (first["cycle_type"] == "natural").to_numpy()
        users, tr = hierarchical(t, a0, seed)
        rh, ess, div = diagnostics(tr, ["mu", "tau", "a", "sa", "g"])
        for name in ("mu", "tau"):
            m, s, lo, hi, _ = summarise(flat(tr, name))
            pop += [dict(seed=seed, par=name, effect=e, mean=m[k], sd=s[k], lo90=lo[k], hi90=hi[k])
                    for k, e in enumerate(OWN)]
        m, s, lo, hi, pp = summarise(flat(tr, "beta"))
        for k, e in enumerate(OWN):
            ppl.append(pd.DataFrame(dict(seed=seed, user=users, effect=e, truth=truth[users, k],
                                         usable=cyc[users] | (k < 5), mean=m[:, k], sd=s[:, k],
                                         lo90=lo[:, k], hi90=hi[:, k], p_pos=pp[:, k])))
        diag.append(dict(seed=seed, seconds=time.time() - t0, max_rhat=rh, min_ess=ess, divergences=div))
        if seed - a.first < a.exact:
            X, y, off, mask = to_arrays(tab, ship, wp.n_users, wp.n_days)
            for pn, (mu, sd) in s3.priors(a.world, a0).items():
                us, tr = phone_exact(t, ship, mu, sd, seed)
                m, s, lo, hi, _ = summarise(flat(tr, "beta"))
                b, lap, blk = map_fit(X, y, off, mask, mu, sd)
                for k, e in enumerate(OWN):
                    ex.append(pd.DataFrame(dict(seed=seed, prior=pn, user=us, effect=e, truth=truth[us, k],
                                                usable=cyc[us] | (k < 5), exact_mean=m[:, k + 1], exact_sd=s[:, k + 1],
                                                exact_lo=lo[:, k + 1], exact_hi=hi[:, k + 1], map=b[us, k + 1],
                                                laplace_sd=lap[us, k + 1], block_sd=blk[us, k + 1])))
        print(tag, diag[-1], flush=True)
        pd.DataFrame(pop).to_csv(out / f"pymc_population_{tag}.csv", index=False)
        pd.concat(ppl).round(4).to_csv(out / f"pymc_people_{tag}.csv.gz", index=False)
        pd.DataFrame(diag).to_csv(out / f"pymc_diagnostics_{tag}.csv", index=False)
        if ex:
            pd.concat(ex).round(4).to_csv(out / f"phone_vs_exact_{tag}.csv.gz", index=False)
