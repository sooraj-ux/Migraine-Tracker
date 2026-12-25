"""Read a zip exported by the Android app into the table the models use.

    from migsim.app_data import read_export
    days = read_export("migraine-log-2026-12-25.zip")

One row per calendar day, with the same column names as ``observe.py``, so
``features.build(days, "v2")`` works on real entries too.

Rules applied here (design doc C-2 and C-3):
* The cutoff for day t is 04:00 the next morning.
* Of all versions of a check-in, only the newest one entered BEFORE the cutoff and
  before any attack that began after day t counts. Later versions cannot be used for
  prediction; symptoms added late go to ``symptoms_retro_obs``.
* No check-in, or one that was removed, means missing (NaN), never "no headache".
* An attack keeps its real date: one at 01:30 on the 26th is an onset on the 26th, which
  the check-in of the 25th could have predicted. The app shows it under the 25th.
* ``start_known`` 0 means only the day of an attack is known; its time reads 04:00.

Not in the export yet: weather. ``pressure_drop`` is 0 and must not be interpreted.
"""

import io
import zipfile
from pathlib import Path

import numpy as np
import pandas as pd

FILES = ["checkins", "sleep", "attacks", "periods"]
CUTOFF = pd.Timedelta(hours=28)          # 04:00 on the following day


def _tables(source):
    source = Path(source)
    if source.is_dir():
        raw = {f: (source / f"{f}.csv").read_text(encoding="utf-8") for f in FILES}
    else:
        with zipfile.ZipFile(source) as z:
            raw = {f: z.read(f"{f}.csv").decode("utf-8") for f in FILES}
    out = {f: pd.read_csv(io.StringIO(t), dtype=str) for f, t in raw.items()}
    for f, c, value in [("checkins", "same_attack", np.nan), ("checkins", "deleted", "0"), ("attacks", "start_known", "1")]:
        if c not in out[f]:          # exports made before app version 0.3.0
            out[f][c] = value
    for t in out.values():
        for c in ("entered_at", "start", "end"):
            if c in t:       # local wall-clock time as the phone showed it
                t[c] = pd.to_datetime(t[c].str.slice(0, 19))
        if "day" in t:
            t["day"] = pd.to_datetime(t["day"])
    return out


def _newest(t, key):
    return t.sort_values("entered_at", kind="stable").groupby(key).tail(1)


def _n_symptoms(s):
    return np.nan if pd.isna(s) else 0 if s == "none" else len(s.split())


def read_export(source, user=0) -> pd.DataFrame:
    t = _tables(source)
    att = _newest(t["attacks"], "attack")
    att = att[att["deleted"] == "0"]
    firsts = [x["day"].min() for x in t.values() if "day" in x and len(x)]
    lasts = [x["day"].max() for x in t.values() if "day" in x and len(x)]
    if len(att):
        firsts.append(att["start"].min().normalize())
        lasts.append(att["start"].max().normalize())
    if not firsts:
        raise ValueError("The export is empty.")
    days = pd.date_range(min(firsts), max(lasts))
    rows = []
    for d in days:
        c = t["checkins"][t["checkins"]["day"] == d]
        later = att.loc[att["start"] >= d + pd.Timedelta(days=1), "start"]
        cutoff = min([d + CUTOFF, *later])
        intime = c[c["entered_at"] < cutoff].sort_values("entered_at").tail(1)
        late = c[c["entered_at"] >= cutoff].sort_values("entered_at").tail(1)
        intime, late = intime[intime["deleted"] == "0"], late[late["deleted"] == "0"]
        r = dict(user=user, date=d, checkin=int(len(intime) > 0))
        one = intime.iloc[0] if len(intime) else pd.Series(dtype=object)
        for name, col in [("stress_obs", "stress"), ("alcohol_drinks", "alcohol"), ("caffeine", "caffeine")]:
            r[name] = float(one.get(col, np.nan))
        r["alcohol_obs"] = np.nan if np.isnan(r["alcohol_drinks"]) else float(r["alcohol_drinks"] > 0)
        r["symptoms_prosp_obs"] = _n_symptoms(one.get("symptoms", np.nan))
        extra = _n_symptoms(late.iloc[0]["symptoms"]) if len(late) else np.nan
        r["symptoms_retro_obs"] = max(0.0, np.nan_to_num(extra) - np.nan_to_num(r["symptoms_prosp_obs"]))

        s = t["sleep"]
        s = s[(s["day"] == d) & (s["entered_at"] < cutoff)].sort_values("entered_at").tail(1)
        r["sleep_obs"] = r["awakenings_obs"] = np.nan
        if len(s):
            mins = [int(x[:2]) * 60 + int(x[3:]) for x in (s.iloc[0]["bed"], s.iloc[0]["wake"])]
            r["sleep_obs"] = ((mins[1] - mins[0]) % 1440) / 60
            r["awakenings_obs"] = float(s.iloc[0]["awakenings"])

        a = att[att["start"].dt.normalize() == d]
        # "Yes, a headache" in a check-in also counts, unless it is just a further day of
        # an attack that is already in the attack log.
        going_on = ((att["start"].dt.normalize() < d) & (att["end"] >= d)).any()
        # An attack logged between midnight and 4 am is what that evening's "yes" was about.
        tonight = (att["start"] >= d + pd.Timedelta(days=1)) & (att["start"] < d + CUTOFF) & (att["kind"] == "headache")
        last = c.sort_values("entered_at", kind="stable").tail(1)
        said_yes = bool(((last["headache"] == "1") & (last["deleted"] == "0") & (last["same_attack"] != "1")).any())
        if len(last) and tonight.any():
            said_yes = said_yes and last["entered_at"].iloc[0] < att.loc[tonight, "start"].min()
        r["headache_logged"] = int((a["kind"] == "headache").any() or (said_yes and not going_on))
        r["aborted_logged"] = int(len(a) > 0 and not r["headache_logged"])   # prodrome-only treatment
        r["pain_started_logged"] = int((a["pain_started"] == "1").any())
        rows.append(r)
    out = pd.DataFrame(rows)

    per = _newest(t["periods"], "day")
    starts = per.loc[per["deleted"] == "0", "day"]
    out["cycle_window"] = 0.0
    for p in starts:                                    # logged starts, day -2 .. +3
        out.loc[out["date"].between(p - pd.Timedelta(days=2), p + pd.Timedelta(days=3)), "cycle_window"] = 1.0
    out["pressure_drop"] = 0.0
    out["onset"] = (out["headache_logged"] | out["aborted_logged"]).astype(int)
    out["day"] = np.arange(len(out))
    return out
