# Migraine Tracker

An Android app for keeping a migraine diary, plus the open research behind a question we
want to answer honestly: **can a phone learn what comes before *your* attacks?**

![Four screens: today, evening check-in, attack form, history calendar](docs/screens/overview.png)

*Pictures use made-up entries.*

> **Early test version, not medical advice.** The app keeps a diary. It does not diagnose or
> predict anything, and it does not replace a doctor. The research so far uses simulated
> people only; nothing has been validated on real ones.

## What the app does today
- An evening check-in in under a minute, or one tap for "No headache, no symptoms".
- An attack log that is always dim, because light hurts during a migraine.
- Sleep, optional period tracking, and a calendar where a day without an entry shows as
  "Not logged", never as headache-free.
- A silent evening reminder, and an export of everything you entered.
- **Private:** the app has no internet permission, so entries stay on your phone unless you
  export them. Uninstalling it deletes them.

## What the research found so far
All from simulation, with the assumptions listed in each write-up:
- A first personal finding takes about 10 months of logging (median).
- The app cannot honestly say "this trigger doesn't affect you", even after 3 years.
- If the warning phase of an attack already disturbs sleep, bad sleep can look like a cause
  when it isn't.
- Even with perfect records, predicting tomorrow is modest (AUC about 0.70). The simulation
  was tuned to match published diary studies, so this is not independent evidence.

That is why the first release only keeps a diary and shows no risk score.

## What is in here
| Folder | What |
|---|---|
| [`app/`](app) | Android app (Kotlin, Jetpack Compose); [why it looks the way it does](app/DESIGN.md) |
| [`simulation/`](simulation) | Python simulations: [stage 2](simulation/README.md), [stage 3](simulation/STAGE3.md), and the reader for the app's export |
| [`docs/design.md`](docs/design.md) | the science, the model and the safety rules |

## Try it
**App:** download the newest test APK from the [releases page](../../releases). Test builds are
signed with a key that is public in this repository, so anyone could sign a look-alike:
install them only from here, and don't rely on them for your only medical record.
To build it yourself, open this folder in Android Studio, or run `./gradlew assembleDebug`.

**Simulation:**
```
cd simulation
python -m pip install -r requirements.txt
python -m pytest -q
python run_experiment.py --seeds 4
```

## Contributing
Bug reports, corrections to the science and better ideas are welcome. Please **don't post
your own health entries or export files** in issues; describe the problem with made-up data.
Every pull request runs the app and Python tests automatically.

## Licence
[GPL-3.0](LICENSE): you may use, change and share this, and versions you distribute must stay
open under the same licence. The typeface, Atkinson Hyperlegible Next, has its own
[SIL Open Font License](app/src/main/assets/Atkinson-Hyperlegible-Next-OFL.txt).
