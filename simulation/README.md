# Simulation: testing the model's data rules before building the app

This folder carries out **section 6** of the design doc
(`migraine-prediction-science-and-model.md`, now v2.1). We invent a world where we
*know* the true trigger effects. Then we damage the data the way real app users
would, and check which pipeline gets the truth back. v2.1 repeats everything over
20 random seeds, so we can tell real differences from luck.

```
python -m pip install -r requirements.txt
python run_experiment.py            # 20 seeds x 200 people x 1 year, ~6 min on 2 cores
python run_experiment.py --seeds 4  # quick look
python run_experiment.py --summarise-only   # rebuild summary.md from saved CSVs
python -m pytest -q                 # 12 sanity checks, ~4 s
```

The full tables are in `results/summary.md`; every fitted number per seed is in the
`*_by_seed.csv` files.

## How it works (one picture per file)

| File | What it is | Physical intuition |
|---|---|---|
| `migsim/params.py` | every knob: true effects, recording behaviour, the 8 scenarios | the "lab bench settings" |
| `migsim/world.py` | true daily life of each simulated person | a leaky capacitor (trigger load Z) charging toward a **moving** breakdown voltage (threshold f(d) and the cycle) |
| `migsim/observe.py` | what the app records | a faulty sensor: early treatment hides attacks, calm days go unlogged, symptoms get ticked after the fact |
| `migsim/features.py` | three ways to turn records into a table, plus the four C-1 labelling options | `oracle` = perfect sensor, `naive` = believe the faulty sensor, `v2` = the doc's correction rules |
| `migsim/model.py` | logistic model with one intercept per person, logging weights, scoring | each person has their own baseline height; triggers tilt everyone the same way |
| `migsim/experiment.py` | one complete run for one seed | |
| `run_experiment.py` | runs many seeds in parallel and writes the summary and plot | |

**Leaky load and the λ convention.** Every trigger is a bucket with a hole:
`Z[t] = (1−λ)·Z[t−1] + λ·x[t]`. λ is the weight on the *newest* day (the usual
exponential-smoothing α). λ = 1 means "yesterday only" (alcohol, a pressure drop);
λ = 0.3 means a half-life of about 2 days (sleep debt). Half-life = ln 0.5 / ln(1−λ).
λ is fixed from the literature, not learned (doc M-3). Unit tests pin this down.

**Gap rule.** On a day with no entry, x is replaced by the person's running mean
of what they logged before. So the bucket drains (or fills) toward the person's own
level at that trigger's own speed.

**Symptoms are a thermometer, not a heater.** In the simulated world, premonitory
symptoms are *produced by* an attack that is about to start. They never cause one,
so they have no "true slope". The oracle's estimate is the target.

## Scenarios

| Scenario | What goes wrong |
|---|---|
| `clean` | nothing (perfect logging) |
| `early_fa05`, `early_fa15`, `early_fa25` | early treatment: half of prodromes are treated before any pain, otherwise 40% are treated at mild pain; 70% of treatments stop the attack. On top, 5 / 15 / 25% of symptom days (2+ symptoms, no attack coming) are treated anyway: false alarms |
| `mnar_logging` | people skip the check-in more on calm days (about 60% logged) |
| `retro_symptoms` | after half of attacks, symptoms are ticked for the day before |
| `hidden_skip` | skipping is also driven by an unrecorded "away / exhausted" spell that raises drinking, sleep irregularity and risk |
| `all` | early treatment (15%) + skipped logging + back-filled symptoms |

## What v2.1 found (20 seeds, means)

### 1. The intervals are honest
With perfect data, the 90% intervals cover the oracle's average in 85–95% of seeds
for every effect, and their width matches the real seed-to-seed spread. So the
coverage numbers below can be trusted.

### 2. C-1: label prodrome-only treatments differently for the two fits
A prodrome-only treatment ("took it before any pain") is sometimes a real attack
that the medicine stopped and sometimes a false alarm. The share that were real
attacks was 0.71, 0.45 and 0.33 at false-alarm rates of 5, 15 and 25%.

| Option | Trigger bias (mean of 7) | Symptom bias | Predicted ÷ true attacks | Verdict |
|---|---|---|---|---|
| (a) count as attack (v2 as written) | 0.016 → 0.064 | +0.08 → +0.37 | 1.05 → 1.26 | rejected: worsens as false alarms rise |
| (b) count as no attack | 0.014 | −0.19 | 0.85 | rejected: always under-predicts |
| (c) leave out of training | **0.006** | −0.12 → −0.03 | 0.88 → 0.93 | **use for the trigger report** |
| (d) half attack, fixed weight 0.5 | 0.018 → 0.047 | −0.05 → +0.11 | **0.94 → 1.04** | **use for the risk prediction** |

(Ranges run from 5% to 25% false alarms.) Leaving the days out (c) creates the
informative-censoring bias the review predicted, but only in the *symptom* effect;
the trigger effects stay clean, and the trigger report has no symptoms in it. The
half weight (d) is not tuned to the true share, which the app can't know, and still
stays within ±6% calibration across the sweep.

![C-1 options](results/c1_labelling.png)

### 3. Everything on: v2.1 vs naive
- Brier skill on all days: v2.1 0.046, naive 0.006, perfect data 0.061. v2.1 wins
  in 20 of 20 seeds.
- Calibration on all days: v2.1 0.99, naive **0.51** (naive predicts about half
  the real attacks: blank days look like calm days and aborted attacks vanish).
- Trigger report (option c): mean trigger bias 0.015; stress let-down 0.14 vs 0.14
  with perfect data (naive: 0.00).

### 4. Skipped days are much harder
Per-person AUC is about 0.70 on check-in days but about 0.60 on skipped days for
every pipeline without the true symptoms, because the evening symptom checklist is
what carries most of the signal. A separate phone-only model for skipped days did no
better than one model using the gap rule, so v2.1 keeps one model.

### 5. Hidden-factor skipping
With an unrecorded spell driving both skipping and risk, the v2.1 trigger effects
stay within 0.02 of perfect data and calibration stays at 0.97. But even perfect
data loads the hidden cause onto the triggers it travels with (sleep deviation 0.46
against a true 0.30; alcohol 0.46 against 0.40). The report shows associations, not
causes.

### 6. Still true from v2
Back-filled symptoms inflate the naive symptom effect (1.03 vs 0.67) and make a naive
model look far better than it is if they reach the test set; the timestamp rule
removes this completely. With perfect logging, v2 equals the oracle exactly.

## Limitations
- Recording behaviour (treatment, false-alarm, check-in and back-fill rates, the
  hidden-spell strength) is invented, though the false-alarm rate is now swept.
- The fitted model has fixed slopes with person intercepts. Per-person power (how
  long until someone's own trigger report says anything) is untested: stage 3.
- The prodrome does not disturb sleep or stress yet, and λ is the same in the truth
  and the model: both are stage 3 stress tests.
- "Usual sleep" is a running mean, so even perfect data reads sleep deviation a
  little low (0.28 vs 0.30). Compare pipelines with the oracle, not the raw truth.

## Next: stage 3
Hierarchical PyMC model with random slopes; time-to-first-finding per person under
the ROPE rule; prodrome-disturbs-sleep and wrong-λ stress tests; an on-phone refit.
