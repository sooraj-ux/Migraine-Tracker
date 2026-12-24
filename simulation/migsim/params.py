"""All the knobs of the simulation in one place.

Two groups of parameters:

* ``WorldParams``   - the *true* biology we pretend to know. The model we fit later
                      should recover these numbers (design doc v2, section 3.2).
* ``ObsParams``     - how a real user *records* that biology in the app. These are
                      the three distortions from section 6 of the design doc:
                      (a) early treatment, (b) skipped logging on good days,
                      (c) symptoms logged after the fact.

All effects are on the log-odds scale (a coefficient of 0.4 means the odds of an
attack tomorrow are multiplied by exp(0.4) = 1.49).
"""

from dataclasses import dataclass, field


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


@dataclass
class ObsParams:
    # (a) early treatment -------------------------------------------------------
    early_treatment: bool = False
    p_treat_if_prodrome: float = 0.5   # user takes early medication when prodrome felt
    p_abort: float = 0.7               # ... and it stops the attack
    p_false_alarm_treat: float = 0.15  # treats on a non-attack day with >=2 symptoms

    # (b) skipped logging, more often on good days (missing not at random) --------
    mnar_logging: bool = False
    checkin_logit_base: float = 0.0    # ~50 % check-in on a calm, symptom-free day
    checkin_logit_per_symptom: float = 0.6
    checkin_logit_per_stress: float = 0.15   # per point above 5
    checkin_logit_headache: float = 2.5      # headache today -> very likely opens app
    p_attack_logged_with_checkin: float = 0.98
    p_attack_logged_without_checkin: float = 0.85

    # (c) symptoms logged after the fact (recall bias) ---------------------------
    retrospective_symptoms: bool = False
    p_backfill: float = 0.5            # after an attack, goes back and edits yesterday
    backfill_extra_symptom_p: float = 0.25  # each of 9 items "remembered"

    @classmethod
    def scenario(cls, name: str) -> "ObsParams":
        """Named scenarios used by run_experiment.py."""
        flags = {
            "clean":         dict(),
            "early_treat":   dict(early_treatment=True),
            "mnar_logging":  dict(mnar_logging=True),
            "retro_symptoms": dict(retrospective_symptoms=True),
            "all":           dict(early_treatment=True, mnar_logging=True,
                                  retrospective_symptoms=True),
        }
        if name not in flags:
            raise ValueError(f"unknown scenario {name!r}; choose from {list(flags)}")
        return cls(**flags[name])


SCENARIOS = ["clean", "early_treat", "mnar_logging", "retro_symptoms", "all"]
