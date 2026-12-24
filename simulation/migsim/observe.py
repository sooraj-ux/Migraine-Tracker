"""Turn the true world into what the app would actually record.

The three distortions from design doc section 6:

(a) early treatment   - medication taken during the prodrome/mild phase stops some
                        attacks. The diary shows "no headache" on a day that was
                        really an attack day (doc C-1).
(b) MNAR logging      - people open the app more on bad days; calm days are often
                        skipped (doc C-3). Some attacks on skipped days are never
                        logged.
(c) retrospective     - after an attack, people go back and tick symptoms for
    symptoms            yesterday ("now that I think of it, I was yawning").
                        These entries are time-stamped *after* the attack began
                        (doc C-2).

Output columns ending in ``_obs`` are app data (NaN = nothing entered). The true
columns are kept alongside so we can score models against reality later.
"""

import numpy as np
import pandas as pd

from .params import ObsParams
from .world import expit


def observe(world: pd.DataFrame, o: ObsParams, seed: int = 1) -> pd.DataFrame:
    rng = np.random.default_rng(seed)
    parts = []
    for _, w in world.groupby("user", sort=False):
        parts.append(_observe_user(w.reset_index(drop=True), o, rng))
    return pd.concat(parts, ignore_index=True)


def _observe_user(w: pd.DataFrame, o: ObsParams, rng) -> pd.DataFrame:
    n = len(w)
    onset = w["onset"].to_numpy()
    recur = w["recurrence"].to_numpy().copy()
    symptoms = w["symptoms"].to_numpy()
    prodrome = w["prodrome"].to_numpy()

    # ---- (a) early treatment --------------------------------------------------
    # Two moments to treat a real attack: during the prodrome (no pain yet), or once
    # mild pain has started. A false alarm is always "symptoms only, no pain".
    early_treated = np.zeros(n, dtype=int)
    aborted = np.zeros(n, dtype=int)
    pain_started = np.zeros(n, dtype=int)   # answer to "had the pain started?"
    if o.early_treatment:
        for t in range(1, n):
            if onset[t]:
                if prodrome[t - 1] and rng.random() < o.p_treat_if_prodrome:
                    early_treated[t] = 1                     # prodrome only
                elif rng.random() < o.p_treat_mild_pain:
                    early_treated[t] = 1
                    pain_started[t] = 1                      # mild pain
                if early_treated[t] and rng.random() < o.p_abort:
                    aborted[t] = 1
                    if t + 1 < n:
                        recur[t + 1] = 0  # an aborted attack does not come back
            elif recur[t] == 0 and symptoms[t - 1] >= 2 and rng.random() < o.p_false_alarm_treat:
                # Treated on symptoms that were not going to become an attack.
                early_treated[t] = 1
                aborted[t] = 1
    headache = ((onset == 1) & (aborted == 0)) | (recur == 1)

    # ---- (b) who opens the app on which day -----------------------------------
    if o.mnar_logging:
        eta = (o.checkin_logit_base
               + o.checkin_logit_per_symptom * symptoms
               + o.checkin_logit_per_stress * (w["stress"].to_numpy() - 5)
               + o.checkin_logit_headache * headache
               + o.checkin_logit_spell * w["spell"].to_numpy())   # unseen by the app
        checkin = rng.random(n) < expit(eta)
        p_log = np.where(checkin, o.p_attack_logged_with_checkin, o.p_attack_logged_without_checkin)
        logged = rng.random(n) < p_log
    else:
        checkin = np.ones(n, dtype=bool)
        logged = np.ones(n, dtype=bool)

    headache_logged = (headache & logged).astype(int)
    aborted_logged = ((aborted == 1) & logged).astype(int)

    def masked(col):
        return np.where(checkin, w[col].to_numpy(dtype=float), np.nan)

    out = w.copy()
    out["checkin"] = checkin.astype(int)
    out["stress_obs"] = masked("stress")
    out["awakenings_obs"] = masked("awakenings")
    out["sleep_obs"] = masked("sleep_hours")
    out["alcohol_obs"] = masked("alcohol")
    out["symptoms_prosp_obs"] = masked("symptoms")   # entered before the cutoff
    out["headache_logged"] = headache_logged
    out["aborted_logged"] = aborted_logged
    out["early_treated"] = early_treated
    out["aborted_true"] = aborted
    out["pain_started_logged"] = pain_started * ((aborted_logged == 1) | (headache_logged == 1))

    # ---- (c) symptoms ticked after the attack had started ----------------------
    retro = np.zeros(n)
    if o.retrospective_symptoms:
        event_logged = (onset == 1) & ((headache_logged == 1) | (aborted_logged == 1))
        for t in np.flatnonzero(event_logged):
            if t >= 1 and rng.random() < o.p_backfill:
                retro[t - 1] += rng.binomial(9, o.backfill_extra_symptom_p)
    # Stored separately: in the real app this is "entry timestamp > attack onset".
    out["symptoms_retro_obs"] = retro
    return out
