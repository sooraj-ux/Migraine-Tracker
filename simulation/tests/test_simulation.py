"""Sanity checks. Run with:  python -m pytest -q   (from the simulation/ folder)."""

from dataclasses import replace

import numpy as np
import pandas as pd
import pytest

from migsim.features import build, ewma_with_gaps, label_variant
from migsim.model import add_logging_weights, fit_logit, model_columns, score
from migsim.observe import observe
from migsim.params import ObsParams, WorldParams, scenario
from migsim.world import simulate_world

SMALL = WorldParams(n_users=40, n_days=300)


@pytest.fixture(scope="module")
def world():
    return simulate_world(SMALL, seed=3)


@pytest.fixture(scope="module")
def obs_all(world):
    return observe(world, scenario("all", SMALL)[1])


def test_everyone_is_episodic(world):
    headache_days = (world.onset + world.recurrence).groupby(world.user).sum()
    per_month = headache_days / (SMALL.n_days / 30.4)
    assert per_month.max() < 15          # doc scope: episodic migraine only
    assert per_month.mean() > 1


def test_no_new_attack_inside_48h(world):
    for _, u in world.groupby("user"):
        starts = np.flatnonzero(u.onset.to_numpy())
        assert np.all(np.diff(starts) >= 2)


# ---- lambda convention: Z[t] = (1 - lam) Z[t-1] + lam x[t] ----------------------

def test_lambda_one_means_yesterday_only():
    x = np.array([0, 3, 1, 0, 2], float)
    assert np.allclose(ewma_with_gaps(x, lam=1.0), x)


def test_small_lambda_means_long_memory():
    x = np.r_[10.0, np.zeros(9)]                    # one spike, then nothing
    z = ewma_with_gaps(x, lam=0.3, prior=0.0)
    assert z[0] == pytest.approx(3.0)              # lam x the spike
    assert z[1] == pytest.approx(3.0 * 0.7)        # keeps 1 - lam of it each day
    half_life = np.log(0.5) / np.log(1 - 0.3)      # about 1.94 days
    assert z[2] < z[0] / 2 < z[1] and 1.9 < half_life < 2.0


def test_gap_decays_toward_personal_mean():
    x = np.r_[np.full(20, 4.0), np.full(15, np.nan)]   # logs 4 every day, then stops
    z = ewma_with_gaps(x, lam=0.5, prior=0.0, prior_days=3)
    running_mean = 4.0 * 20 / 23                         # weak prior of 0 worth 3 days
    assert z[-1] == pytest.approx(running_mean, abs=1e-3)


# ---- data rules ------------------------------------------------------------------

def test_clean_v2_matches_oracle(world):
    """With perfect logging, the v2 rules must not distort anything."""
    obs = observe(world, ObsParams())
    cols = model_columns("v2", with_symptoms=False)
    oracle = fit_logit(build(obs, "oracle", SMALL), cols).coef_table()
    v2 = fit_logit(label_variant(add_logging_weights(build(obs, "v2", SMALL)), "a"), cols).coef_table()
    assert np.allclose(oracle.estimate, v2.estimate, atol=0.03)


def test_v2_never_sees_backfilled_symptoms(world):
    obs = observe(world, ObsParams(retrospective_symptoms=True))
    assert obs.symptoms_retro_obs.sum() > 0
    v2 = build(obs, "v2", SMALL)
    merged = v2.merge(obs[["user", "day", "symptoms_prosp_obs"]], on=["user", "day"])
    assert np.allclose(merged.symptoms.fillna(-1), merged.symptoms_prosp_obs.fillna(-1))


def test_v2_skips_the_48h_window(obs_all):
    v2 = build(obs_all, "v2", SMALL)
    for lab in "abcd":
        t = label_variant(v2, lab)
        assert (t.loc[t.in_model == 1, "d_next"] >= 2).all()


def test_label_variants(obs_all):
    v2 = add_logging_weights(build(obs_all, "v2", SMALL))
    ponly = (v2.ponly_next == 1) & (v2.row_ok == 1)
    assert ponly.sum() > 0
    a, b, c, d = (label_variant(v2, lab) for lab in "abcd")
    assert (b.loc[ponly, "y"] == 0).all()                       # (b) no attack
    assert (c.loc[ponly, "in_model"] == 0).all()                # (c) left out
    extra = d[d.dup == 1]                                       # (d) half and half
    assert len(extra) == (ponly & (d.loc[d.dup == 0, "in_model"] == 1)).sum()
    assert (extra.y == 1).all()
    orig = d[(d.dup == 0) & ponly.reindex(d.index, fill_value=False) & (d.in_model == 1)]
    assert np.allclose(orig.weight.to_numpy() + extra.weight.to_numpy(),
                       v2.loc[orig.index, "weight"].to_numpy())


def test_hidden_spells_only_change_what_they_should():
    base = simulate_world(SMALL, seed=5)
    spells = simulate_world(replace(SMALL, hidden_spells=True), seed=5)
    assert base.spell.sum() == 0 and spells.spell.mean() > 0.05
    assert np.allclose(base.stress, spells.stress)              # untouched exposure
    on = spells.spell == 1
    assert spells.loc[on, "alcohol"].mean() > base.loc[on, "alcohol"].mean()


# ---- model and scoring -----------------------------------------------------------

def test_solver_matches_statsmodels():
    sm = pytest.importorskip("statsmodels.api")
    rng = np.random.default_rng(0)
    n_users, n = 15, 3000
    df = pd.DataFrame({"user": rng.integers(0, n_users, n), "x1": rng.normal(size=n),
                       "x2": rng.binomial(1, 0.3, n).astype(float)})
    alpha = rng.normal(-1.5, 0.5, n_users)
    eta = alpha[df.user] + 0.7 * df.x1 - 0.4 * df.x2
    df["y"] = (rng.random(n) < 1 / (1 + np.exp(-eta))).astype(int)
    df["in_model"] = 1
    ours = fit_logit(df, ["x1", "x2"]).coef_table().estimate
    X = pd.concat([pd.get_dummies(df.user, dtype=float), df[["x1", "x2"]]], axis=1)
    ref = sm.GLM(df.y, X, family=sm.families.Binomial()).fit().params[["x1", "x2"]]
    assert np.allclose(ours.to_numpy(), ref.to_numpy(), atol=1e-3)


def test_fast_auc_matches_sklearn():
    from sklearn.metrics import roc_auc_score
    rng = np.random.default_rng(1)
    n = 3000
    df = pd.DataFrame({"user": rng.integers(0, 20, n), "truth_y": rng.binomial(1, 0.15, n)})
    df["p"] = np.clip(0.1 + 0.2 * df.truth_y + rng.normal(0, 0.1, n), 0.01, 0.99)
    df["base"] = 0.15
    ref = np.median([roc_auc_score(g.truth_y, g.p) for _, g in df.groupby("user")])
    assert score(df, ["p"], "base").loc["p", "median_auc"] == pytest.approx(ref)
