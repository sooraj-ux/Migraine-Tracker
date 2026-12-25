# Migraine Tracker

An Android app that estimates tomorrow's migraine risk for people with **episodic
migraine**, from a short daily check-in plus automatic phone data (weather, cycle).
It reports *associations, not causes*, and only suggests low-cost behavioural steps.
Not medical advice.

The science and the model are described in the design doc
`migraine-prediction-science-and-model.md` (v2.1), which is kept in the project notes.

## Repository layout

| Folder | Status | What |
|---|---|---|
| `simulation/` | ✅ stages 2 and 3 done | Python simulation that tests the model's data rules before any app code (doc section 6). See `simulation/README.md` (stage 2) and `simulation/STAGE3.md` (stage 3). |
| `app/` | ✅ first version, logging only | Android app (Kotlin, Jetpack Compose). No predictions, no internet access. See `app/README.md`. |
| `backend/` | maybe | only if cross-user pooling is needed; the weekly refit runs on the phone by default |

## Quick start (simulation)

```
cd simulation
python -m pip install -r requirements.txt
python run_experiment.py --seeds 4   # quick; drop --seeds for the full 20
python -m pytest -q
```
