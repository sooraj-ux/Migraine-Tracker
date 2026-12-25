# Migraine prediction: the science and a mathematical model — v2.1

*Research notes for the Migraine Tracker App. v2 (Dec 2026) added the fixes from the first scientific critique (IDs like C-1 refer to it). v2.1 (25 Dec 2026) adds the rules settled by the 20-seed simulation and the second critique (IDs like S-1); see section 6. Not medical advice.*

> **Status of this document (26 Dec 2026).** This is v2.1, written before stage 3 and before the app existed. Three things have since changed and will go into the next version:
> 1. The first app release only keeps a diary. It shows **no risk bands** (sections 3.3 and 4 still describe them).
> 2. "No meaningful link for you" (section 3.3) is out of reach: no simulated person got there in 3 years.
> 3. A warning phase that disturbs sleep or stress can fake a trigger, so sleep and stress findings need a caution.
>
> See [`simulation/STAGE3.md`](../simulation/STAGE3.md) for the evidence.

**Scope of v1 app:** adults with **episodic migraine** (fewer than 15 headache days/month). The person is assumed to have **only an Android phone**; wearables are optional.

---

## 1. What the evidence says

1. **Migraine is cyclic, not just reactive.** Brain excitability changes over the days between attacks, and the hypothalamus/brainstem become more active in the ~24–48 h before pain. In the brainstem "tone" model the brain moves between normal → threshold → attack states. Triggers tip a brain that is already near threshold.
2. **Many "triggers" are early symptoms.** Chocolate cravings, light sensitivity and skipped meals are often premonitory. **Sleep disruption, appetite change and stress/mood shifts can go both ways** (the prodrome disturbs them too; C-3). The app therefore reports **predictive associations, never proven causes**.
3. **Prediction is possible but modest.** Diary-only models reach AUC ≈ 0.65–0.73. Higher published numbers (0.84–0.89) are partly **pooled across people**, i.e. they separate frequent sufferers from rare ones. That is not the same as predicting a given person's next day (E-1).

### Key studies
| Study | Data | Result | Caveat |
|---|---|---|---|
| Houle et al. 2017, *Headache* | 95 people, 4,626 diary days | AUC 0.73 on training data, **0.65** on validation; well calibrated | Stress only |
| Lipton et al. 2014, *Neurology* | 17 people, 110 attacks | **A drop in stress** → OR 1.5–1.9 over the next 6–18 h; stress level alone not predictive | Small; the stress drop could partly be prodromal |
| Giffin et al. 2003, *Neurology* | 97 people | Premonitory symptoms predict attacks: tiredness 72%, concentration 51%, stiff neck 50% | Selected people who notice symptoms |
| Bertisch et al. 2020, *Neurology* | actigraphy + diary | Sleep fragmentation → OR 1.39 for a headache on day +1; duration/quality not linked | |
| Stanyer et al. 2023, *J Headache Pain* | app data | Sleep interruptions and deviation from usual sleep predicted the next day; total hours did not | |
| Faisal et al. 2026, *J Headache Pain* | 146 people, wearable + diary | Time-series model AUC 0.84 next-day | Check pooled vs per-person |
| Nerivio 2026 (53k users) | app data | AUC 0.89; top feature = 30-day rolling headache severity | **Pooled AUC: mostly between-person skill** |
| Menstrual cycle (IASP; SCCS 2026) | many cohorts | Highest risk on day −2 to +3: >70% higher before, >2× on days 1–3 | Natural cycles; pill users differ |
| Weather reviews (2024, 2025) | mixed | Pressure drops/swings linked to attacks in some people; evidence inconsistent | Weather seems to act **in combination** with other triggers → model as interactions, not a standalone weight |

---

## 2. Variables

### Tier A — strongest predictors
| Variable | Source | Encoding |
|---|---|---|
| Recent headache history | attack log | days since last attack (flexible spline); 7/30-day counts |
| Premonitory symptoms | checklist (timestamped): yawning, fatigue, neck stiffness, light/sound sensitivity, poor concentration, cravings, thirst, mood change, frequent urination | count, or per-symptom binary |
| Cycle phase | cycle log; **type: natural / combined pill / other hormonal / irregular-perimenopause / not applicable** | natural: window day −2…+3 of *predicted* next period; pill: pill-free interval days; irregular: no cycle feature |
| Stress decline (let-down) | evening stress 0–10 | negative part of Δstress; length of high-stress runs |
| Sleep irregularity / awakenings | morning entry + phone signals | awakenings; \|sleep − personal mean\|; wake-time shift; **U-shaped** (both too little and oversleeping) |

### Tier B — mixed evidence, individual
Δ barometric pressure (weather API; threshold-shaped, e.g. drops > ~5 hPa), temperature/humidity swings, skipped meals, water, caffeine *change*, alcohol, unusual exercise, screen time (weak).

### Tier C — log only as possible early symptoms
Chocolate, cheese, bright light.

### Context / regime variables
Preventive medication (name, start/stop date) → triggers a **regime reset** (3.2). Contraception change → same.

### Outcomes and interventions (C-1)
- **Attack event** = headache onset **OR an early-treated/aborted attack**. Recorded with start time, severity, aura, medication and whether it worked.
- **"Had the pain started?" (v2.1, S-1):** every early treatment is logged with this yes/no question.
  - **Yes (treated at mild pain)** → always an attack event.
  - **No (treated on premonitory symptoms only)** → a separate "prodrome-only treatment" record. Some of these were real attacks that the medicine stopped; others were false alarms. How they are labelled is fixed in 3.3.
- **New-attack rule (N-1):** headache returning within **48 h** of the previous one (e.g. after medication wears off) counts as the *same attack* (recurrence) and does not start a new event.
- **Intervention log:** early acute medication, and optionally behavioural actions taken on risk days.
- **Acute-medication days per month** → medication-overuse warning.

---

## 3. The mathematical model

### 3.1 Physical intuition
A **charging capacitor with a moving breakdown voltage**. Triggers charge a leaky "load" L; the brain's threshold T drifts down over the migraine cycle and with hormones. When L approaches T an attack becomes likely. After the attack the system discharges and T rises again. **This is not perfectly monotonic:** a short recurrence/cluster window comes first, then a refractory recovery. Premonitory symptoms are *sensor readings* of being near threshold, not charge.

### 3.2 Equations (fixed prediction timing; C-2)

**Prediction target:** at the evening cutoff of day *t*, predict an attack event on day **t+1**:

```
logit P(y_{i,t+1} = 1 | history up to cutoff t, no attack ongoing) =
    α_i + Σ_k β_{k,i} · Z_{k,i,t} + f(d_{i,t}) + γ_i · CycleRisk_{i,t+1}
    + Σ_j θ_j · s_{j,i,t} + Σ interactions
```

**Normalised leaky load per trigger (M-2, M-3):**

```
Z_{k,t} = (1 − λ_k) · Z_{k,t−1} + λ_k · x_{k,t}
```

This is an exponentially weighted moving average, so Z stays on the same scale as x.

**λ convention (v2.1, P-1):** λ is the weight on the *newest* day (the usual exponential-smoothing α, as in pandas `ewm(alpha=…)`). λ = 1 means "yesterday only"; a small λ means a long memory. Half-life = ln 0.5 / ln(1 − λ) days. Code comments and a unit test pin this down.

λ_k is **fixed per trigger class from the literature, not learned per person** (more learned parameters would make the too-few-attacks problem worse):
- fast (alcohol, missed meal, pressure drop): λ ≈ 0.8–1 (effectively the last day only)
- medium (stress decline, sleep fragmentation): λ ≈ 0.5
- slow (sleep debt, long stress runs): λ ≈ 0.25–0.35 (half-life ≈ 2–3 days)

**Threshold terms:**
- f(d): **non-monotonic spline** over days since the last attack, which can represent recurrence/cluster risk at small d and refractory recovery after that (N-1).
- CycleRisk_{t+1}: known in advance from the predicted cycle (so using day t+1 causes no leakage).

**Non-linearities (population level only):** threshold on Δpressure, U-shape for sleep deviation, and weather × (stress or poor sleep) interactions. These are estimated on pooled data; individuals only get random intercepts/slopes on the main terms.

**Data rules:**
- **Prospective only (C-2):** an entry counts only if its device timestamp is before the cutoff *and* before any attack onset. Symptoms logged retrospectively are stored but excluded from training and evaluation.
- **Missing days (MNAR, C-3):** one-tap "no headache today / all fine" check-in. A day without a check-in is **missing, never assumed headache-free**. Track each user's logging rate and show it to the user.
- **Logging-propensity weights are mandatory (v2.1, S-2).** Fit P(check-in tomorrow | today's stress, today's symptoms, person) on days with nothing logged the next day. Weight each kept calm day by 1 / that probability (floored at 0.05); event days keep weight 1. Without this, the "missing" rule alone still biased the stress let-down effect (0.20 vs 0.14 with perfect data). The weights assume skipping depends mostly on things the app records; a hidden-factor stress test (section 6) showed they held up there, but real skipping may differ.
- **Gap rule for the leaky loads (v2.1, S-2):** on a day with no entry, each trigger's x is replaced by the person's running mean of what they logged *before* that day (a weak prior worth 3 days). Because Z = (1 − λ)Z + λx, the load decays toward the person's own baseline at that trigger's own speed. A stress let-down needs two logged days; otherwise its load follows the same fill. On a skipped day the symptom count is filled the same way when a prediction is needed.
- **Wearables:** extra terms plus a missing-data indicator; users without a watch get exactly the core model.

### 3.3 Fitting, personalisation and the trigger report

- **Starting values (M-2):** take the literature log-odds ratios, **shrink them (×0.5)** and give them wide uncertainty (sd ≈ 0.5) to allow for double-counting between correlated predictors.
- **Fitting (M-4):** a **full hierarchical refit weekly** (e.g. PyMC/Stan on the backend, or a lighter approximation on the phone), not daily Laplace updates. Use block bootstrap / account for clustering over time so the uncertainty bands are honest.
- **Interventions (C-1):** early-treated attacks count as events. Days with a non-medication intervention get an intervention indicator so the model doesn't learn "risk factors don't matter".
- **Two fits (v2.1, S-5):** premonitory symptoms are an *effect* of the coming attack. The **trigger report** comes from a model **without** symptoms; the **risk prediction** uses a model **with** them.
- **Labelling prodrome-only treatments (v2.1, S-1; chosen by the 20-seed simulation):**
  - **Trigger report:** leave the days predicting a prodrome-only treatment **out of training** (option c). It recovered the trigger effects best at every false-alarm rate tested (5–25%): mean bias 0.006, interval coverage 0.91–0.92. It biases the symptom effect low, which doesn't matter because this fit has no symptoms.
  - **Risk prediction:** count a prodrome-only treatment as **half an attack** (option d): the row enters once as an attack and once as no attack, each with weight 0.5. The weight is **fixed**, not tuned to the true share of real attacks, which the app cannot know. It gave the best calibration across the sweep (predicted ÷ true attacks 0.94–1.04). Its Brier skill was the best at 15% false alarms and with every recording problem on; option (a) was slightly ahead at 5%, and option (c) level at 25%.
  - **Rejected:** counting them as attacks (v2 as written: over-predicts by up to 26% and inflates the symptom effect as false alarms rise) and as no attack (under-predicts by 15% at every rate).
  - The clock for "days since last attack" ignores prodrome-only treatments in both fits.
- **Regime changes (3.2):** starting or stopping a preventive medicine or contraception adds a regime covariate. Earlier data is down-weighted rather than letting slow updates take months to catch up.
- **Trigger report rules (M-1):**
  - Show an effect as "likely linked to your attacks" only if the 90% credible interval is entirely > 0.
  - Say "**no meaningful link for you**" only if the 90% interval lies entirely inside a ROPE (e.g. β ∈ [−0.15, +0.15]). This typically needs dozens of attacks.
  - Otherwise: "**Not enough data yet**", with a progress indicator.
  - Always phrase as association ("tends to come before your attacks"), not cause.
- **Cold start:** risk shown as low/medium/high bands only. No percentages until the per-person calibration is acceptable.

### 3.4 Later upgrades
Point-process models (Hawkes/renewal) with sub-daily timing; time-series ML (only if it beats the logistic model **per person**); wearable signals (HRV, skin temperature, EDA) as optional terms.

### 3.5 Evaluation (E-1, 4.3)
- **Primary:** **per-person** AUC and **Brier Skill Score** against two baselines: (a) the person's base rate; (b) days since last attack + 30-day rolling frequency. Report the median across users. Pooled AUC is secondary only.
- Calibration plots per risk band.
- **Forward-in-time validation** only (train on the past, test on the future).
- **Timestamp rule applies to testing too (v2.1, S-3):** test predictions use only what had been entered before the cutoff. Letting back-filled symptoms into the test set made a naive model look excellent (AUC 0.82 vs a real 0.70).
- **Score every day (v2.1, S-3):** report all days, check-in days and skipped days separately. In simulation, skipped days are much harder (per-person AUC about 0.60 vs 0.70), because the evening symptoms are missing. A separate phone-only model for skipped days did no better than one model with the gap rule, so v2.1 keeps a single model.
- **Gate criteria (v2.1):** judged over many random seeds (≥ 20), not one run: calibration (predicted ÷ true attacks) within about ±10% on all days; 90% intervals covering the perfect-data estimate about 90% of the time; trigger bias small against the perfect-data estimate. A Brier-skill margin of a few thousandths between two models is noise and is not a gate.
- **Decision Curve Analysis (net benefit)** across alert thresholds, weighing an early-handled true positive against a false alarm, before enabling alerts.
- Base-rate reality: at ~13% daily risk, even good models have PPV ≈ 25–35% at sensitive thresholds.

---

## 4. App logic

**Daily inputs (≤60 s):**
- Morning: sleep. Pre-filled only when the phone's guess is confident; otherwise asked with nothing pre-selected (to avoid anchoring).
- Evening (one check-in, also counts as "logged today"): stress 0–10, mood, premonitory checklist, caffeine/alcohol/meals/water.
- Automatic: weather from location, predicted cycle day.
- Events: attack/aborted attack, severity, aura, medication taken and whether it worked; preventive/contraception changes.
- Early treatment logging asks one extra question: **"Had the pain started when you took it?"** (yes / no, symptoms only).

**Outputs and safety rules (N-2):**
- Risk band for tomorrow with the top 2–3 contributing factors. **Alerts are opt-in**, at a user-chosen sensitivity, phrased calmly ("a bit more likely than usual"), with no red alarms.
- **On risk days: low-cost behavioural suggestions only.** Keep sleep and meal times regular, drink water, wind down gradually after stress, keep plans flexible.
- **Medication is mentioned only when actual symptoms or pain appear** (treat early, as the user's doctor advised). It is never suggested pre-emptively because of a predicted risk.
- Acute-medication days per month approaching the overuse limit → warn and suggest seeing a doctor.
- Perimenstrual pattern detected → suggest discussing period-related prevention with a doctor.
- Monthly report following the rules in 3.3.
- Chronic-pattern detection (≥15 headache days/month) → say the model isn't designed for this and suggest a doctor visit.

---

## 5. Phone-only design

- "Pressure" = **barometric pressure** from a weather API (no hardware needed; use the phone's barometer as a bonus if it has one).
- Passive signals: screen-off/first-unlock (sleep timing), night unlocks (rough proxy for awakenings), Google Sleep API, phone step counter, location → weather, screen time (weak).
- Each passive guess carries a confidence. Low confidence → ask the user instead of pre-filling.
- Skip camera-based heart rate.

---

## 6. Simulation

Code and full results: [`simulation/`](../simulation).

### 6.1 Stage 2 (done): testing the data rules
Simulated 200 users × 1 year with known trigger effects, a cycle and a recurrence-then-refractory pattern, then added (a) early treatment (during the prodrome, or at mild pain) plus false-alarm treatment, (b) skipped logging on good days, (c) symptoms logged after the fact, and (d) skipping driven by a hidden "away / exhausted" factor. v2.1 ran 20 seeds and compared perfect data (oracle), a naive pipeline and the v2 rules.

Key results (means over 20 seeds):
- 90% intervals are honest with perfect data (coverage 0.85–0.95 for every effect), but a little too narrow with every recording problem on: the trigger report averages 0.84, and pressure drop 0.70. Stage 3 should check this. *(It did: the pressure-drop figure was mostly chance.)*
- With all recording problems on, the v2.1 rules beat naive on Brier skill in 20 of 20 seeds (0.046 vs 0.006, all days). Naive under-predicts risk by about half on all days (predicted ÷ true 0.51); v2.1 is at 0.99.
- Skipped logging: naive loses the stress let-down effect entirely (0.00 vs 0.14); v2.1 recovers 0.14.
- Hidden-factor skipping: v2.1 trigger effects stay within 0.02 of perfect data and calibration at 0.97. But even perfect data loads a hidden cause onto the triggers it travels with (sleep deviation 0.46 vs a true 0.30), a reminder that the report shows associations, not causes.
- C-1 labelling: see 3.3.

### 6.2 Stage 3: hierarchical model and personalisation
*Done since. This is the plan as written; the results are in [`simulation/STAGE3.md`](../simulation/STAGE3.md).*
- Hierarchical PyMC model with random slopes; ≥ 10–20 seeds; check credible-interval coverage.
- **Per-person power (S-4):** measure how many months each user takes to get a first "likely linked" or "no meaningful link" finding under the ROPE rule. At ~37 attacks a year this may exceed a year for many users.
- Stress tests: prodrome that disturbs sleep and stress (reverse causation, S-5); true λ different from the model's λ.
- Prepare an on-phone refit (MAP/Laplace with shipped population priors) as the default, so data stays on the device.
- In parallel: draft the human-ethics protocol and consent form for the stage 4 logging pilot.

---

## 7. References
- Houle TT et al. 2017. https://pmc.ncbi.nlm.nih.gov/articles/PMC5950708
- Lipton RB et al. 2014. https://pmc.ncbi.nlm.nih.gov/articles/PMC4001194
- Giffin NJ et al. 2003. https://pubmed.ncbi.nlm.nih.gov/12654956/
- Bertisch SM et al. 2020. https://pmc.ncbi.nlm.nih.gov/articles/PMC7080287
- Stanyer EC et al. 2023. https://pmc.ncbi.nlm.nih.gov/articles/PMC10486047/
- Stubberud A et al. 2023. https://discovery.ucl.ac.uk/10168944/2/Matharu_03331024231169244.pdf
- Time-series ML from mHealth data, 2026. https://pubmed.ncbi.nlm.nih.gov/41913100/
- Smartwatch ANS & sleep prediction. https://pmc.ncbi.nlm.nih.gov/articles/PMC12687821/
- Nerivio next-day model (news). https://www.medicalnewstoday.com/articles/ai-model-predicts-next-day-migraine-risk-91-precision-large-study
- IASP hormonal fact sheet. https://www.iasp-pain.org/wp-content/uploads/2022/10/9-HormonalChanges.pdf
- Perimenstrual SCCS study 2026. https://journals.sagepub.com/doi/10.1177/03331024261436415
- Barometric pressure review 2025. https://pmc.ncbi.nlm.nih.gov/articles/PMC12617017
- Whether Weather Matters with Migraine 2024. https://pubmed.ncbi.nlm.nih.gov/38358443/
- Brainstem threshold model. https://pmc.ncbi.nlm.nih.gov/articles/PMC4412887/figure/F1
- Triggers vs premonitory symptoms. https://pmc.ncbi.nlm.nih.gov/articles/PMC8068686
- Chocolate review. https://pmc.ncbi.nlm.nih.gov/articles/PMC7146545
- Scientific critique of v1 (unpublished review, Dec 2026).
- Scientific critique of the v2 status report and simulation (unpublished review, 25 Dec 2026), IDs S-1 to S-5, P-1.
