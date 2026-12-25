"""All the knobs of the simulation in one place.

Two groups of parameters:

* ``WorldParams``   - the *true* biology we pretend to know. The model we fit later
                      should recover these numbers (design doc, section 3.2).
* ``ObsParams``     - how a real user *records* that biology in the app:
                      (a) early treatment (and false-alarm treatment),
                      (b) skipped logging on good days,
                      (c) symptoms logged after the fact.

All effects are on the log-odds scale (a coefficient of 0.4 means the odds of an
attack tomorrow are multiplied by exp(0.4) = 1.49).

Lambda convention (used everywhere): Z[t] = (1 - lam) * Z[t-1] + lam * x[t].
lam is the weight on the NEWEST day, the usual exponential-smoothing "alpha"
(pandas' ``ewm(alpha=...)``). So lam = 1 means "yesterday only" (no memory) and a
small lam means a long memory. Half-life in days = ln(0.5) / ln(1 - lam).
"""

from dataclasses import dataclass, field, replace


@dataclass
class WorldParams:
    n_users: int = 200
    n_days: int = 365

    # Personal baseline: alpha_i ~ Normal(mean, sd). -2.6 gives roughly 3 attacks a
    # month once the trigger loads are added, i.e. episodic migraine.
    alpha_mean: float = -2.6
    alpha_sd: float = 0.4

    # Between-person spread of every trigger slope (random slopes in the truth;
    # the fitted model only estimates the population mean, as in the doc).
    slope_sd_frac: float = 0.3

    # ---- trigger effects (per unit of the *load* Z, see doc 3.2) -------------
    # name: (true beta, lambda of the leaky load)
    triggers: dict = field(default_factory=lambda: {
        "letdown":   (0.15, 0.5),   # per point of stress *decrease* (0-10 scale)
        "awakenings": (0.25, 0.5),  # per night awakening
        "sleep_dev": (0.30, 0.3),   # per hour away from personal mean sleep (U-shape)
        "alcohol":   (0.40, 1.0),   # yes/no, last day only
        "pressure_drop": (0.15, 1.0),  # barometric drop > 5 hPa, yes/no
    })
    # Weather acts mostly in combination (doc table): extra effect of a pressure drop
    # on a night with >= 3 awakenings.
    beta_drop_x_poor_sleep: float = 0.5

    # Menstrual window: day -2 .. +3 around period start, natural cycles only.
    gamma_cycle: float = 0.8
    frac_natural_cycle: float = 0.5

    # Days-since-last-attack curve f(d) for d >= 2: a small cluster bump right after
    # the 48 h recurrence window, then a refractory dip that recovers over ~2 weeks.
    #   f(d) = c1*exp(-(d-2)/tau1) - c2*exp(-(d-2)/tau2)
    f_c1: float = 1.2
    f_tau1: float = 1.2
    f_c2: float = 1.4
    f_tau2: float = 5.0

    # Same attack coming back the next day (counts as the same attack, rule N-1).
    p_recurrence: float = 0.25

    # Premonitory symptoms (9-item checklist) are *produced by* an approaching attack.
    # They are a sensor reading, not a cause (doc 3.1).
    # Tuned so a full model lands near the published per-person AUC (~0.7).
    p_prodrome: float = 0.4           # attack tomorrow -> noticeable prodrome today
    prodrome_symptom_p: float = 0.12  # each of 8 further items, given a prodrome
    baseline_symptom_p: float = 0.07  # each of 9 items on an ordinary day

    # ---- hidden "away / exhausted" spells (v2.1 stress test, off by default) ----
    # A factor the app never records. During a spell the person drinks more, sleeps
    # more irregularly, has a slightly higher attack risk on top of that, and (in
    # observe.py) logs much less. This makes skipping depend on something unseen.
    hidden_spells: bool = False
    spell_start_p: float = 0.03    # chance a spell starts on a given day
    spell_end_p: float = 0.25      # chance it ends on a given day (mean ~4 days)
    spell_risk: float = 0.4        # direct extra log-odds the next day (unmeasured)
    spell_alcohol_add: float = 0.2  # extra daily chance of alcohol
    spell_sleep_sd: float = 1.6    # sleep varies more (normal: 0.9 h)

    # ---- stage 3: people really differ (off by default) ------------------------
    # Each trigger (and the menstrual window) affects a given person with this
    # probability; otherwise its true effect for them is exactly 0. Active effects
    # are divided by the same number, so the population AVERAGE stays the same.
    active_prob: float = 1.0

    # ---- stage 3: the warning phase disturbs sleep and stress (off by default) --
    # On a day with a noticeable prodrome the coming attack itself causes extra
    # awakenings, odd sleep and higher stress. These extras do NOT cause attacks.
    prodrome_disturbs: bool = False
    disturb_awakenings: float = 1.0   # mean number of extra awakenings
    disturb_sleep_h: float = 1.0      # hours too long or too short (random sign)
    disturb_stress: float = 1.5       # points added to that day's stress


@dataclass
class ObsParams:
    # (a) early treatment -------------------------------------------------------
    early_treatment: bool = False
    p_treat_if_prodrome: float = 0.5   # treats during the prodrome, BEFORE any pain
    p_treat_mild_pain: float = 0.4     # otherwise, treats once mild pain has started
    p_abort: float = 0.7               # early treatment stops the attack
    p_false_alarm_treat: float = 0.15  # treats on a non-attack day with >=2 symptoms

    # (b) skipped logging, more often on good days (missing not at random) --------
    mnar_logging: bool = False
    checkin_logit_base: float = 0.0    # ~50 % check-in on a calm, symptom-free day
    checkin_logit_per_symptom: float = 0.6
    checkin_logit_per_stress: float = 0.15   # per point above 5
    checkin_logit_headache: float = 2.5      # headache today -> very likely opens app
    checkin_logit_spell: float = -2.0        # hidden spell -> rarely opens app
    p_attack_logged_with_checkin: float = 0.98
    p_attack_logged_without_checkin: float = 0.85

    # (c) symptoms logged after the fact (recall bias) ---------------------------
    retrospective_symptoms: bool = False
    p_backfill: float = 0.5            # after an attack, goes back and edits yesterday
    backfill_extra_symptom_p: float = 0.25  # each of 9 items "remembered"


# name: (world variant, observation settings)
SCENARIO_SPECS = {
    "clean":          ("base", dict()),
    "early_fa05":     ("base", dict(early_treatment=True, p_false_alarm_treat=0.05)),
    "early_fa15":     ("base", dict(early_treatment=True, p_false_alarm_treat=0.15)),
    "early_fa25":     ("base", dict(early_treatment=True, p_false_alarm_treat=0.25)),
    "mnar_logging":   ("base", dict(mnar_logging=True)),
    "retro_symptoms": ("base", dict(retrospective_symptoms=True)),
    "hidden_skip":    ("spells", dict(mnar_logging=True)),
    "all":            ("base", dict(early_treatment=True, mnar_logging=True,
                                    retrospective_symptoms=True)),
}
SCENARIOS = list(SCENARIO_SPECS)


def scenario(name: str, base_world: WorldParams | None = None):
    """Return (WorldParams, ObsParams) for a named scenario."""
    if name not in SCENARIO_SPECS:
        raise ValueError(f"unknown scenario {name!r}; choose from {SCENARIOS}")
    world_kind, obs_kw = SCENARIO_SPECS[name]
    wp = base_world or WorldParams()
    if world_kind == "spells":
        wp = replace(wp, hidden_spells=True)
    return wp, ObsParams(**obs_kw)
