"""The Android app writes these sample files in its own tests, so both sides must agree."""

import zipfile
from pathlib import Path

import numpy as np

from migsim.app_data import FILES, read_export
from migsim.features import build, label_variant

SAMPLE = Path(__file__).parents[2] / "app/src/test/resources/sample_export"


def by_date():
    d = read_export(SAMPLE)
    return d.set_index(d.date.dt.day)


def test_late_answers_do_not_count():
    d = by_date()
    assert d.loc[21, "checkin"] == 1                    # entered 01:15, before the 4 am cutoff
    assert d.loc[21, "symptoms_prosp_obs"] == 0         # not the 3 ticked after the attack
    assert d.loc[21, "symptoms_retro_obs"] == 3
    assert d.loc[23, "checkin"] == 0                    # filled in the next morning
    assert np.isnan(d.loc[23, "stress_obs"])


def test_values_and_events():
    d = by_date()
    assert d.loc[20, ["stress_obs", "symptoms_prosp_obs", "alcohol_obs", "sleep_obs", "awakenings_obs"]].tolist() == [7, 2, 1, 7.25, 2]
    assert d.loc[20, "headache_logged"] == 0            # that attack was deleted
    assert d.loc[22, ["headache_logged", "pain_started_logged"]].tolist() == [1, 1]
    assert d.loc[25, ["headache_logged", "aborted_logged", "pain_started_logged"]].tolist() == [0, 1, 0]
    assert d.loc[24, "checkin"] == 1 and np.isnan(d.loc[24, "stress_obs"])   # one-tap day
    assert d.cycle_window.tolist() == [0, 1, 1, 1, 1, 1]


def test_zip_and_model_table(tmp_path):
    z = tmp_path / "x.zip"
    with zipfile.ZipFile(z, "w") as f:
        for n in FILES:
            f.write(SAMPLE / f"{n}.csv", f"{n}.csv")
    d = read_export(z)
    v2 = label_variant(build(d, "v2"), "c")
    assert len(v2) == len(d) - 1
    assert v2.loc[v2.day == 1, "y"].item() == 1         # the evening of the 21st predicts the 22nd


def test_headache_said_only_in_the_check_in(tmp_path):
    for n in FILES:
        (tmp_path / f"{n}.csv").write_text((SAMPLE / f"{n}.csv").read_text())
    (tmp_path / "attacks.csv").write_text((SAMPLE / "attacks.csv").read_text().split("\n")[0] + "\n")
    d = read_export(tmp_path)
    assert d.set_index(d.date.dt.day).loc[22, "headache_logged"] == 1


def changed(tmp_path, checkins="", attacks=""):
    for n in FILES:
        (tmp_path / f"{n}.csv").write_text((SAMPLE / f"{n}.csv").read_text() + {"checkins": checkins, "attacks": attacks}.get(n, ""))
    d = read_export(tmp_path)
    return d.set_index(d.date.dt.strftime("%m-%d"))


OPEN = "a4,2026-12-27T14:00:00+05:30,headache,2026-12-27T13:00:00+05:30,,,,0,,,,0,1\n"


def test_a_long_attack_is_counted_once(tmp_path):
    yes = "2026-12-28,2026-12-28T21:00:00+05:30,0,1,,,,,,,,{},0\n"
    assert changed(tmp_path, yes.format(1), OPEN).loc["12-28", "onset"] == 0       # "Same attack"
    assert changed(tmp_path, yes.format(0), OPEN).loc["12-28", "onset"] == 1       # "A new one"


def test_removed_check_in_is_a_missing_day(tmp_path):
    d = changed(tmp_path, "2026-12-24,2026-12-24T21:00:05+05:30,1,0,,,none,,,,,,1\n")
    assert d.loc["12-24", "checkin"] == 0


def test_attack_after_midnight_is_one_onset(tmp_path):
    yes = "2026-12-28,2026-12-29T01:40:00+05:30,0,1,,,,,,,,,0\n"
    night = OPEN.replace("a4", "a5").replace("12-27T13:00", "12-29T01:30").replace("12-27T14:00", "12-29T01:45")
    d = changed(tmp_path, yes, night)
    assert d.loc[["12-28", "12-29"], "onset"].tolist() == [0, 1]


def test_exports_from_before_these_columns_still_open(tmp_path):
    for n, k in [("checkins", 2), ("attacks", 1), ("sleep", 0), ("periods", 0)]:
        lines = (SAMPLE / f"{n}.csv").read_text().splitlines()
        (tmp_path / f"{n}.csv").write_text("\n".join(x.rsplit(",", k)[0] if k else x for x in lines) + "\n")
    assert read_export(tmp_path).equals(read_export(SAMPLE))
