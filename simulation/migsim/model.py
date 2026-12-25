"""Fit the logistic model of doc 3.2 and score it the way doc 3.5 asks.

Fitting: a logistic regression with one intercept per person (alpha_i) and shared
slopes (Wald 90% intervals). This is the simplest stand-in for the hierarchical model; the slopes it
gives are the population-average effects that the simulation's truth is built
around. A full PyMC version can replace ``fit_logit`` later without touching the
rest.

Scoring (doc 3.5):
  * forward in time only: train on the first part of the year, test on the rest
  * per-person AUC and Brier Skill Score, reported as the median over people
  * baselines: (a) personal base rate, (b) days-since-last-attack + 30-day count
  * v2.1: every day is scored, with check-in days and skipped days also shown apart
"""

import numpy as np
import pandas as pd

from .features import TRIGGERS, d_bin_names

TRIGGER_COLS = ["Z_" + k for k in TRIGGERS] + ["drop_x_poor_sleep", "cycle_next"]


def model_columns(mode: str, with_symptoms: bool, recency_only=False, base_only=False):
    d_cols = d_bin_names(include_d1=(mode == "naive"))
    if base_only:
        return []
    if recency_only:
        return d_cols + ["count30"]
    cols = TRIGGER_COLS + d_cols
    return cols + (["symptoms"] if with_symptoms else [])


class FittedLogit:
    """Logistic regression with one intercept per person and shared slopes.

    Fitted by Newton's method. The person intercepts make the Hessian an
    "arrow" matrix (diagonal block for the intercepts + a small dense block for
    the slopes), so we solve it with a Schur complement instead of building a
    200-column dummy matrix. Same answer as a GLM with person dummies, far less
    memory. A tiny ridge on the intercepts keeps people with zero events finite.
    """

    def __init__(self, cols, users, ridge=1e-3):
        self.cols = list(cols)
        self.users = np.array(sorted(users))
        self.ridge = ridge

    def _idx(self, df):
        return np.searchsorted(self.users, df["user"].to_numpy())

    def fit(self, df, max_iter=50, tol=1e-8):
        u = self._idx(df)
        X = df[self.cols].to_numpy(float) if self.cols else np.zeros((len(df), 0))
        y = df["y"].to_numpy(float)
        wt = df["weight"].to_numpy(float) if "weight" in df else np.ones(len(df))
        off = df["offset"].to_numpy(float) if "offset" in df else np.zeros(len(df))
        U, K = len(self.users), X.shape[1]
        a, b = np.full(U, -2.5), np.zeros(K)

        def loglik(a, b):
            eta = off + a[u] + X @ b
            return np.sum(wt * (y * eta - np.logaddexp(0, eta))) - 0.5 * self.ridge * (a @ a)

        ll = loglik(a, b)
        for _ in range(max_iter):
            p = expit(off + a[u] + X @ b)
            w = wt * p * (1 - p)
            r = wt * (y - p)
            g_a = np.bincount(u, r, U) - self.ridge * a
            g_b = X.T @ r
            h_aa = np.bincount(u, w, U) + self.ridge
            h_ab = np.zeros((U, K))
            for k in range(K):
                h_ab[:, k] = np.bincount(u, w * X[:, k], U)
            h_bb = (X * w[:, None]).T @ X
            S = h_bb - h_ab.T @ (h_ab / h_aa[:, None])
            db = np.linalg.lstsq(S, g_b - h_ab.T @ (g_a / h_aa), rcond=None)[0] if K else b * 0
            da = (g_a - h_ab @ db) / h_aa
            step = 1.0                                  # step-halving keeps Newton stable
            while step > 1e-4:
                ll_new = loglik(a + step * da, b + step * db)
                if ll_new >= ll - 1e-10:
                    break
                step /= 2
            a, b = a + step * da, b + step * db
            converged = abs(ll_new - ll) < tol
            ll = ll_new
            if converged:
                break
        self.a, self.b = a, b
        # Uncertainty: "sandwich" covariance clustered by person. Days from the same
        # person are not independent, and IPW weights break the usual formula, so
        # this gives more honest intervals than the plain inverse Hessian (doc 3.3).
        if K:
            S_inv = np.linalg.pinv(S)
            xbar = h_ab / h_aa[:, None]                 # weighted person means of X
            score = r[:, None] * (X - xbar[u])          # per-day score for the slopes
            G = np.zeros((U, K))
            for k in range(K):
                G[:, k] = np.bincount(u, score[:, k], U)
            self.cov_b = S_inv @ (G.T @ G) @ S_inv
        else:
            self.cov_b = np.zeros((0, 0))
        return self

    def coef_table(self, level=0.90):
        from scipy.stats import norm
        z = norm.ppf(0.5 + level / 2)
        se = np.sqrt(np.diag(self.cov_b))
        return pd.DataFrame({"estimate": self.b, "lo90": self.b - z * se,
                             "hi90": self.b + z * se}, index=self.cols)

    def predict_logit(self, df):
        X = df[self.cols].to_numpy(float) if self.cols else np.zeros((len(df), 0))
        return self.a[self._idx(df)] + X @ self.b


def fit_logit(table: pd.DataFrame, cols, rows_mask=None) -> FittedLogit:
    rows = table["in_model"] == 1
    if rows_mask is not None:
        rows &= rows_mask
    df = table[rows]
    return FittedLogit(cols, sorted(df["user"].unique())).fit(df)


def add_logging_weights(v2: pd.DataFrame, train_mask=None) -> pd.DataFrame:
    """Inverse-probability weights for skipped logging (doc 3.2, C-3).

    In the v2 table an attack day is known whether or not the user checked in, but
    a calm day is known only if they checked in the next evening. People skip calm
    days more, and skip more when they feel fine, so calm days are under-sampled
    in a way that depends on how they were doing.

    We model P(check-in tomorrow | today's stress, today's symptoms, person) on
    days where nothing was logged tomorrow, and give each kept calm day a weight
    of 1 / that probability, so calm days count as often as they really happen.
    Today's values are only a proxy for tomorrow's mood, so this fixes most but
    not all of the bias.
    """
    v2 = v2.copy()
    p = checkin_probability(v2, train_mask)
    calm_known = (v2["event_logged_next"] == 0).to_numpy()
    v2["weight"] = np.where(calm_known, 1.0 / np.clip(p, 0.05, 1.0), 1.0)
    return v2


def checkin_probability(v2: pd.DataFrame, train_mask=None) -> np.ndarray:
    """P(check-in tomorrow | today's stress, today's symptoms, person), per row.

    Fitted on all checked-in days with no attack event logged the next day; the
    outcome is "checked in tomorrow" (1) or "skipped" (0).
    """
    rows = (v2["checkin_today"] == 1) & (v2["event_logged_next"] == 0)
    if train_mask is not None:
        rows &= train_mask
    prop_df = v2.loc[rows, ["user", "stress_today", "symptoms_at_cutoff", "checkin_next"]]
    prop_df = prop_df.rename(columns={"checkin_next": "y"}).assign(in_model=1)
    prop = fit_logit(prop_df, ["stress_today", "symptoms_at_cutoff"])
    p = np.ones(len(v2))
    ok = v2["user"].isin(prop.users).to_numpy() & v2["stress_today"].notna().to_numpy()
    p[ok] = expit(prop.predict_logit(v2[ok]))
    return p


def add_logging_offset(v2: pd.DataFrame, train_mask=None) -> pd.DataFrame:
    """The same correction as an OFFSET instead of weights (stage 3).

    Attack days are kept whatever happens; a calm day is kept only with
    probability q. Among kept days the odds of an attack are therefore 1/q times
    too high, i.e. the log-odds are shifted by -log(q). Putting that known shift
    into the model gives an ordinary likelihood, so Bayesian fits stay valid
    (weights would pretend there are more days of data than there are).
    """
    v2 = v2.copy()
    v2["offset"] = -np.log(np.clip(checkin_probability(v2, train_mask), 0.05, 1.0))
    return v2


def expit(x):
    return 1.0 / (1.0 + np.exp(-x))


def score(eval_df: pd.DataFrame, prob_cols, base_col):
    """Per-person AUC and Brier Skill Score (vs base_col), plus calibration.

    median_auc / median_bss : medians over people who had at least one attack and
                              one attack-free day in the scored set (doc 3.5)
    calib_ratio             : total predicted risk / total true attacks
                              (1.0 = right on average; >1 over-predicts)

    AUC per person uses the rank form (Mann-Whitney), computed for all people at
    once: AUC = (sum of the attack days' ranks - n1(n1+1)/2) / (n1 * n0).
    """
    df = eval_df
    g = df.groupby("user")
    n1 = g["truth_y"].sum()
    n0 = g["truth_y"].count() - n1
    usable = (n1 > 0) & (n0 > 0)
    b_base = ((df[base_col] - df["truth_y"]) ** 2).groupby(df["user"]).mean()
    out = {}
    for c in prob_cols:
        ranks = g[c].rank(method="average")
        rank_sum = (ranks * df["truth_y"]).groupby(df["user"]).sum()
        auc = (rank_sum - n1 * (n1 + 1) / 2) / (n1 * n0)
        b_model = ((df[c] - df["truth_y"]) ** 2).groupby(df["user"]).mean()
        bss = 1 - b_model / b_base
        out[c] = {"median_auc": float(auc[usable].median()) if usable.any() else np.nan,
                  "median_bss": float(bss[usable].median()) if usable.any() else np.nan,
                  "calib_ratio": float(df[c].sum() / max(df["truth_y"].sum(), 1)),
                  "n_people": int(usable.sum())}
    return pd.DataFrame(out).T
