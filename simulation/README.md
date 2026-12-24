# Simulation: testing the v2 model rules before building the app

This folder carries out **section 6** of the design doc
(`migraine-prediction-science-and-model.md`, v2). We invent a world where we *know*
the true trigger effects. Then we damage the data the way real app users would,
and check which model gets the truth back.

```
python -m pip install -r requirements.txt
python run_experiment.py          # ~30 s: 200 people x 1 year x 5 scenarios
python -m pytest -q               # sanity checks
```

The results are written to `results/` (`summary.md` has the full tables).

## How it works (one picture per file)

| File | What it is | Physical intuition |
|---|---|---|
| `migsim/params.py` | every knob: true effects, recording behaviour | the "lab bench settings" |
| `migsim/world.py` | true daily life of each simulated person | a leaky capacitor (trigger load Z) charging toward a **moving** breakdown voltage (threshold f(d) and the cycle) |
| `migsim/observe.py` | what the app records | a faulty sensor: (a) early treatment hides attacks, (b) calm days go unlogged, (c) symptoms get ticked after the fact |
| `migsim/features.py` | three ways to turn records into a table | `oracle` = perfect sensor, `naive` = believe the faulty sensor, `v2` = the doc's correction rules |
| `migsim/model.py` | logistic model with one intercept per person, plus scoring | each person has their own baseline height; triggers tilt everyone the same way |
| `run_experiment.py` | runs all scenarios and writes the tables and plot | |

**Leaky load.** Every trigger is a bucket with a hole. Each day's exposure x is poured in,
and a fraction λ of the old level is swapped for the new one:
`Z[t] = (1−λ)·Z[t−1] + λ·x[t]`. With λ = 1 the bucket only remembers yesterday
(alcohol, a pressure drop). With λ = 0.3 its half-life is about 2 days (sleep debt).
λ is fixed from the literature, not learned (doc M-3).

**Symptoms are a thermometer, not a heater.** In the simulated world, premonitory
symptoms are *produced by* an attack that is about to start. They never cause one.
So symptoms have no "true slope". The oracle's estimate is the target.

## What the experiment found (seed 0, 200 people, 1 year)

### 1. Trigger effects: v2 fixes most of the bias

Log-odds effects, with all three recording problems switched on (truth → oracle / naive / v2):

| effect | truth | oracle | naive | v2 |
|---|---|---|---|---|
| stress let-down | 0.15 | 0.15 | **−0.01** | 0.11 |
| night awakenings | 0.25 | 0.22 | 0.16 | 0.19 |
| sleep deviation | 0.30 | 0.21 | 0.12 | 0.23 |
| menstrual window | 0.80 | 0.76 | **0.57** | 0.68 |
| premonitory symptoms | – | 0.67 | 0.84 | 0.87 |

![coefficients](results/coefficients_all.png)

* **Skipped logging (C-3)** causes the worst naive error: the stress let-down effect
  disappears completely (0.00). Treating a blank day as "stress 0" creates fake
  "stress dropped" days that are not followed by attacks. v2 marks the day as missing
  and reweights calm days by 1 / P(check-in). That brings it back to 0.13. Without the
  reweighting it overshoots (0.20), because people check in more when stressed.
  **The logging-propensity step in doc 3.2 is needed, not optional.**
* **Back-filled symptoms (C-2)** inflate the naive symptom effect (1.02 vs 0.67). If
  they also leak into the test set, the naive model *looks* excellent (per-person AUC
  0.82 vs a real 0.70). This is the most dangerous failure, because it looks like success.
  v2's timestamp rule removes it completely.
* **Early treatment (C-1)** hides attacks from the naive model and shrinks every
  trigger (the cycle effect falls from 0.76 to 0.56). Counting early-treated attacks as
  events helps (0.69). It does **not** fully fix it, for the reason below.

### 2. A new problem found: "false-alarm" early treatment

Users also take early medication on days when **no attack was coming**. The v2 rule
counts those days as events too. In this simulation they outnumbered the real aborted
attacks (1,218 vs 1,013). That inflates the symptom effect (0.89 vs 0.67) and dilutes
the triggers. With false alarms switched off, v2 matches the oracle exactly
(cycle 0.76, symptoms 0.67).

**Suggested doc change:** when logging an early-treated attack, ask *"had the pain
started?"*. Count "treated at mild pain" as an event. Keep "treated on symptoms only"
as a separate, weaker outcome for a sensitivity analysis.

### 3. Prediction: honest numbers are modest, as the literature says

Per-person, forward-in-time, scored against the true outcome (median over 200 people):

| model | AUC | Brier Skill Score vs base rate |
|---|---|---|
| base rate (baseline a) | 0.50 | 0.00 |
| days-since + 30-day count (baseline b) | 0.56 | 0.00 |
| naive | 0.70 | 0.065 (and under-predicts: mean 0.10 vs true 0.13) |
| naive, symptoms leaking into the test set | *0.82* | *0.28* ← fake |
| **v2** | **0.70** | **0.063** (mean 0.14 vs true 0.13) |
| oracle (perfect data) | 0.70 | 0.084 |

* The AUC hardly changes between naive and v2, because both rank days mostly by
  symptoms. Naive's damage shows in the **trigger report** (wrong effects) and in
  **calibration** (it under-predicts risk by about 25%).
* An AUC of about 0.70 matches published diary-only models (Houle 0.65–0.73). The
  Brier skill is small, which agrees with the doc's warning about base rates (PPV ~25–35%).

### 4. Smaller notes
* `Z_letdown|with_symptoms` in `summary.md`: putting symptoms (an *effect* of the
  coming attack) in the same model as triggers can soak up part of the trigger effects.
  Here the effect is small (0.14 vs 0.15), but the trigger report is fitted **without**
  symptoms to be safe. Symptoms stay in the prediction model.
* Sleep deviation comes out at 0.21, not 0.30, even in the oracle. The app has to
  estimate each person's "usual sleep" from a running mean, and that measurement noise
  pulls the slope toward zero. Compare v2 with the oracle, not with the raw truth.
* Intervals are 90% Wald intervals using a **sandwich covariance clustered by person**,
  so they account for days from the same person being linked and for the IPW weights.

## Limitations / next steps
1. Test the "had the pain started?" split (finding 2) as a v2.1 rule.
2. Replace the fixed-slope logistic with the hierarchical PyMC model (random slopes),
   and test the trigger-report rules (CI > 0 / ROPE / "not enough data") per person.
3. Prodrome feedback: let the prodrome also disturb sleep and stress (doc C-3), and see
   how much fake "trigger" effect appears.
4. Repeat over many seeds to check that the 90% intervals cover the oracle about 90% of the time.
5. Decision-curve analysis for alert thresholds (doc 3.5).
