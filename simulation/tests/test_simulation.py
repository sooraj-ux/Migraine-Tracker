"""Sanity checks. Run with:  python -m pytest -q   (from the simulation/ folder)."""

import numpy as np
import pandas as pd
import pytest

from migsim.features import build
from migsim.model import add_logging_weights, fit_logit, model_columns
from migsim.observe import observe
from migsim.params import ObsParams, WorldParams
from migsim.world import simulate_world

SMALL = WorldParams(n_users=40, n_days=300)


@pytest.fixture(scope="module")
def world():
    return simulate_world(SMALL, seed=3)


def test_everyone_is_episodic(world):
    headache_days = (world.onset + world.recurrence).groupby(world.user).sum()
    per_month = headache_days / (SMALL.n_days / 30.4)
    assert per_month.max() < 15          # doc scope: episodic migraine only
    assert per_month.mean() > 1


def test_no_new_attack_inside_48h(world):
    for _, u in world.groupby("user"):
        starts = np.flatnonzero(u.onset.to_numpy())
        assert np.all(np.diff(starts) >= 2)


def test_clean_v2_matches_oracle(world):
    """With perfect logging, the v2 rules must not distort anything."""
    obs = observe(world, ObsParams.scenario("clean"))
    cols = model_columns("v2", with_symptoms=False)
    oracle = fit_logit(build(obs, "oracle", SMALL), cols).coef_table()
    v2 = fit_logit(add_logging_weights(build(obs, "v2", SMALL)), cols).coef_table()
    assert np.allclose(oracle.estimate, v2.estimate, atol=0.03)


def test_v2_never_sees_backfilled_symptoms(world):
    obs = observe(world, ObsParams.scenario("retro_symptoms"))
    assert obs.symptoms_retro_obs.sum() > 0
    v2 = build(obs, "v2", SMALL)
    merged = v2.merge(obs[["user", "day", "symptoms_prosp_obs"]], on=["user", "day"])
    assert np.allclose(merged.symptoms.fillna(-1), merged.symptoms_prosp_obs.fillna(-1))


def test_v2_skips_the_48h_window(world):
    obs = observe(world, ObsParams.scenario("all"))
    v2 = build(obs, "v2", SMALL)
    assert (v2.loc[v2.in_model == 1, "d_next"] >= 2).all()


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
