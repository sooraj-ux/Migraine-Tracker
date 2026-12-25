# Migraine Log (Android app)

The first version only keeps a diary. It makes no predictions and shows no risk bands.
It has no internet permission, so entries stay on the phone unless you export them.

## Getting it onto a phone
Every push builds an APK. The newest one is on the `test-build` branch
(`migraine-log-test.apk`), next to pictures of each screen in `screens/`.
Open the APK on the phone and allow the install. Newer test builds install over older
ones and keep the entries, because they share the test key in `app/test-builds.keystore`.
That key is not secret: a public release needs its own private key.

## Where things are (in Python terms)
| Folder | What it does |
|---|---|
| `data/Entries.kt` | the records, like dataclasses |
| `data/LogDatabase.kt` | saving and loading them (SQLite) |
| `logic/Days.kt` | plain functions about days: status, counts, newest version |
| `logic/Export.kt` | writes the zip of CSV files |
| `reminder/Reminder.kt` | the silent evening nudge |
| `ui/` | one file per screen; `LogViewModel.kt` connects screens to the database. Look and wording: [`DESIGN.md`](DESIGN.md) |

## Four rules the code protects
1. **Rows are only added.** A change adds a new version with its own entry time, so the
   model can tell what was known before the 4 am cutoff.
2. **Not logged is never "no headache".**
3. **No answer is filled in for you.** Unanswered stays empty in the export. That includes an
   attack's start: `start_known` is 0 when the person chose "Not sure of the time".
4. **One attack is counted once.** If an earlier attack has no end, the check-in asks whether
   today's headache is the same one (`same_attack`).

An attack between midnight and 4 am is shown under the evening before, but stored and
exported with its real time. Changing the stored columns needs a new database version and
its schema file in `schemas/`; `UpdateTest` checks that old entries survive.

## Using the export in Python
```python
from migsim.app_data import read_export      # run from simulation/
days = read_export("migraine-log-2026-12-25.zip")
```

## Not in this version
Weather, phone sleep detection, preventive-medicine and contraception changes, more than
one medicine per attack, a printable doctor summary, and anything that predicts.
