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
