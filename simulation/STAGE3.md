# Stage 3: does the app learn anything about *one* person, and how fast?

Stage 2 tested the data rules on 200 people pooled. Stage 3 gives every person their
own trigger effects and asks what one phone can conclude. All data are simulated, and
the recording behaviour is invented; nothing here has been tested on real people.

![Main results](results/stage3/stage3_findings.png)

## Main results

1. **A first finding takes about 10 months (median).** With realistic logging, 57% of
   people have at least one "likely linked" finding within a year and 81% within three
   years. People who track a menstrual cycle wait 7 months; everyone else waits 17.
2. **"No meaningful link" never appears.** Nobody reached it in 3 years, under any
   starting values. The rule needs an uncertainty (sd) of about 0.09; the best anyone
   reached with neutral starting values was 0.15. A looser rule ("changes your odds by
   less than 1.5 times on a typical trigger day") was reached by 30% after 3 years.
3. **The warning phase can fake a trigger.** If the coming attack itself disturbs
   sleep, triggers with *zero* true effect look strong: awakenings 0.43 and sleep length
   0.83 log-odds, "linked" in 20 of 20 runs. Stress let-down turns negative and is missed.
   Adjusting for symptoms does not help. Using only days *before* the last evening does,
   for sleep and awakenings (-0.01 and 0.00), but not for let-down.
4. **The phone can do the maths itself.** The quick phone calculation agrees with the
   full posterior on 98-99% of findings, with the same interval width (ratio 0.99-1.00).
   Correcting the width with 14-day blocks changed nothing useful.
5. **Knowledge from other people cuts both ways.** At one year the full hierarchical
   model gives 1.4 findings per person, but 18% of them are wrong: a person whom a
   trigger does not affect is told it does because it affects most others.
   A stricter 97.5% rule gives 0.8 per person, 10% wrong; 99% gives 0.4, 4% wrong.

## How it was tested

Each trigger truly affects a person with probability 0.6; otherwise its effect is
exactly 0. Average effects match stage 2.

| Run | Size | Question |
|---|---|---|
| Phone model | 10 seeds x 200 people x 3 years, refitted monthly | waiting time, wrong findings |
| Hierarchical PyMC | 10 seeds x 200 people x 1 year | group and personal coverage |
| Phone vs exact | 3 seeds, 3 sets of starting values, 10,008 intervals | is the quick maths right? |
| Coverage gap | 40 seeds | which recording problem causes it? |
| Warning phase, wrong lambda, fixes | 20 seeds each | stress tests |

"Realistic logging" = skipped check-ins, early treatment and back-filled symptoms.
The phone model has 7 personal numbers (baseline, 5 triggers, cycle). The
days-since-attack curve and the pressure x poor-sleep term ship with the app.

Skipped logging is now corrected with an **offset** instead of weights. Kept days have
attack odds 1/q too high (q = chance that a calm day is logged), so -log(q) goes into the
model as a known shift. Results match the weights, and it is valid in a Bayesian model.

## Phone model: starting values matter

Realistic logging. "Wrong" = share of findings about a trigger with no true effect.

| Starting values | Finding by 3 / 12 / 36 months | Wrong, 12 / 36 months |
|---|---|---|
| Neutral (0 +- 0.5) | 10% / 46% / 75% | 7% / 9% |
| Design doc (half the literature value +- 0.5) | 18% / 57% / 81% | 9% / 13% |
| Pilot (true population average and spread) | 41% / 72% / 89% | 16% / 19% |

Wrong findings build up because the report is re-checked every month.

Real triggers found, design-doc starting values:

| Trigger | 1 year | 3 years |
|---|---|---|
| Menstrual window | 85% | 100% |
| Night awakenings | 47% | 72% |
| Alcohol | 16% | 52% |
| Stress let-down | 7% | 23% |
| Sleep length | 4% | 18% |
| Pressure drop | 0% | 10% |

An earlier "hint" at 80% certainty reaches 94% of people in a year, but 26% are wrong.

## Hierarchical model

- Population averages: 90% intervals cover the truth 90% of the time (54 of 60).
- Personal effects: 88%, slightly below 90%. Likely reasons are the small low bias
  from messy logging and the bell-curve assumption, when really a trigger either
  affects someone or does not.
- Convergence: no divergences; r-hat up to 1.02 except seed 7 (1.04). Leaving seed 7 out
  does not change personal coverage. Bulk ESS was 93-277, so tail figures are rough.

## Other checks

- **Coverage gap from stage 2.** Early treatment plus skipped logging gives 0.88
  average coverage and 0.90 for pressure drop. The 0.70-0.80 seen earlier for pressure
  drop was chance: that scenario only added back-filled symptoms, which these rules
  never use, so it is the same model with different random draws. What remains is a
  small low bias, mostly gone (0.91) if nobody treats before pain.
- **Wrong lambda** hardly affects prediction (AUC changes by at most 0.003) but
  distorts reported effects: about a third too small if real memory is longer, up to
  about 40% too large if shorter.
- **Unrecorded risk spells** lower the phone's coverage to 0.88 after 3 years. Blocks do
  not fix this, because the estimates are shifted, not just uncertain.

## Limits

- The disturbance in result 3 is my choice: in 40% of attacks, one extra awakening on
  average, sleep off by 1 hour and 1.5 extra stress points, for one day. A warning
  phase longer than a day would also defeat the "older days" fix.
- The "older days" fix was tested on pooled people with perfect data, not on one phone.
  It is less precise, so personal findings would take longer still.
- The check-in correction uses each person's whole record, not only the days so far.
- The "pilot" starting values use the true population values: a best case.
- Risk prediction (half-attack labels, symptoms) was not re-tested with personal effects.

## Run it again

```
python -m pip install -r requirements.txt -r requirements-stage3.txt
python run_stage3.py gap --seeds 40
python run_stage3.py stress --seeds 20
python run_stage3.py fix --seeds 20
python run_stage3.py phone --seeds 10          # large arrays go to /tmp/stage3_raw
python summarise_stage3.py
python run_stage3_pymc.py --seeds 10 --exact 3  # about 30 min on 2 cores
```
