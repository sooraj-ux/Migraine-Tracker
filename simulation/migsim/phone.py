"""The on-phone model (stage 3): one person, a few parameters, shipped priors.

Each person has 7 numbers of their own: a baseline, five trigger effects and the
menstrual-window effect. Everything else (the days-since-attack curve and the
pressure x poor-sleep interaction) ships with the app as fixed population values.

The fit is a MAP estimate (the peak of the posterior). Two ways to get its width:

* ``laplace``  - curvature at the peak: a sharp peak means a narrow interval.
                 Assumes days are independent once the model terms are known.
* ``block``    - "sandwich" from 14-day blocks of the SAME person: if days inside a
                 fortnight move together, the blocks vary more and it gets wider.

Arrays are (people, days, terms), so all simulated phones are fitted at once.
"""

import numpy as np
import pandas as pd

from .features import TRIGGERS, d_bin_names
from .model import expit

OWN = ["Z_" + k for k in TRIGGERS] + ["cycle_next"]      # personal effects
SHIPPED = ["drop_x_poor_sleep"] + d_bin_names(False)     # fixed population terms
BLOCK = 14


def to_arrays(table: pd.DataFrame, shipped: pd.Series, n_users: int, n_days: int):
    """Lay the model rows out on a (user, day) grid; unusable days get mask 0."""
    t = table[table["in_model"] == 1]
    u, d = t["user"].to_numpy(), t["day"].to_numpy()
    K = len(OWN) + 1
    X = np.zeros((n_users, n_days, K))
    y, off, mask = (np.zeros((n_users, n_days)) for _ in range(3))
    X[u, d, 0] = 1.0
    X[u, d, 1:] = t[OWN].to_numpy(float)
    y[u, d] = t["y"]
    mask[u, d] = 1.0
    off[u, d] = t[SHIPPED].to_numpy(float) @ shipped[SHIPPED].to_numpy()
    if "offset" in t:
        off[u, d] += t["offset"].to_numpy(float)
    return X, y, off, mask


def map_fit(X, y, off, mask, prior_mean, prior_sd, max_iter=40):
    """MAP for every person. Returns estimate, Laplace sd, block-sandwich sd."""
    U, N, K = X.shape
    P0 = np.diag(1.0 / np.asarray(prior_sd) ** 2)
    m0 = np.asarray(prior_mean, float)
    b = np.tile(m0, (U, 1))

    def obj(b):
        eta = off + np.einsum("unk,uk->un", X, b)
        q = np.einsum("uk,kl,ul->u", b - m0, P0, b - m0)
        return (mask * (y * eta - np.logaddexp(0, eta))).sum(1) - 0.5 * q

    cur = obj(b)
    for _ in range(max_iter):
        p = expit(off + np.einsum("unk,uk->un", X, b))
        g = np.einsum("unk,un->uk", X, mask * (y - p)) - (b - m0) @ P0
        Xw = X * (mask * p * (1 - p))[:, :, None]
        H = np.matmul(Xw.transpose(0, 2, 1), X) + P0
        step = np.linalg.solve(H, g[:, :, None])[:, :, 0]
        s = np.ones(U)
        for _ in range(12):                      # step-halving, person by person
            new = obj(b + s[:, None] * step)
            bad = new < cur - 1e-9
            if not bad.any():
                break
            s[bad] /= 2
        b = b + s[:, None] * step
        cur = obj(b)
        if np.abs(s[:, None] * step).max() < 1e-7:
            break
    p = expit(off + np.einsum("unk,uk->un", X, b))
    H = np.matmul((X * (mask * p * (1 - p))[:, :, None]).transpose(0, 2, 1), X) + P0
    Hi = np.linalg.inv(H)
    lap = np.sqrt(np.einsum("ukk->uk", Hi))
    r = X * (mask * (y - p))[:, :, None]
    nb = -(-N // BLOCK)
    pad = np.zeros((U, nb * BLOCK, K))
    pad[:, :N] = r
    G = pad.reshape(U, nb, BLOCK, K).sum(2)
    V = np.matmul(np.matmul(Hi, np.matmul(G.transpose(0, 2, 1), G) + P0), Hi)
    return b, lap, np.sqrt(np.einsum("ukk->uk", V))
