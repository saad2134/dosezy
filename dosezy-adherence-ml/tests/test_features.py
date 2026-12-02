"""Tests for Task 5.1 feature engineering (positive and negative cases)."""

import numpy as np
import pandas as pd
import pytest

from adherence.features import FEATURE_COLUMNS, build_features
from adherence.schema import LOG_COLUMNS, MEDICINE_COLUMNS, REFILL_COLUMNS

AS_OF = pd.Timestamp("2026-10-11 00:00:00")
DELTAS = [0, 10, 20, 0, 10, 20, 0, 10]  # minutes late for the 8 taken doses


def make_logs() -> pd.DataFrame:
    rows = []
    for i in range(10):  # 2026-10-01 (Thu) .. 2026-10-10 (Sat)
        sched = pd.Timestamp("2026-10-01 08:00") + pd.Timedelta(days=i)
        if i < 8:
            status, taken = "TAKEN_ON_TIME", sched + pd.Timedelta(minutes=DELTAS[i])
        elif i == 8:
            status, taken = "MISSED", pd.NaT
        else:
            status, taken = "SKIPPED", pd.NaT
        rows.append(["P1", "M1", sched, status, taken])
    return pd.DataFrame(rows, columns=LOG_COLUMNS)


def make_meds() -> pd.DataFrame:
    return pd.DataFrame([["P1", "M1", 1, 10]], columns=MEDICINE_COLUMNS)


def make_refills() -> pd.DataFrame:
    return pd.DataFrame(columns=REFILL_COLUMNS)


def run(logs=None, meds=None, refills=None) -> pd.DataFrame:
    return build_features(
        make_logs() if logs is None else logs,
        make_meds() if meds is None else meds,
        make_refills() if refills is None else refills,
        AS_OF,
    )


# ---------------------------------------------------------------- positive

def test_one_row_per_patient_with_expected_columns():
    out = run()
    assert list(out.columns) == FEATURE_COLUMNS
    assert list(out.index) == ["P1"]


def test_skip_ratios():
    out = run().loc["P1"]
    assert out["skip_ratio_30d"] == pytest.approx(2 / 10)
    assert out["skip_ratio_7d"] == pytest.approx(2 / 7)


def test_dose_time_std_minutes():
    out = run().loc["P1"]
    assert out["dose_time_std_min"] == pytest.approx(np.std(DELTAS, ddof=1))


def test_weekday_weekend_delta():
    out = run().loc["P1"]
    assert out["weekday_weekend_delta"] == pytest.approx(6 / 7 - 2 / 3)


def test_days_of_stock_left():
    out = run().loc["P1"]
    # stock 10 - 8 taken = 2 pills; rate = 8 taken / 30 days
    assert out["days_of_stock_left"] == pytest.approx(2 / (8 / 30))


def test_refill_delay_days():
    refills = pd.DataFrame(
        [["P1", "M1", pd.Timestamp("2026-09-01"), 30],
         ["P1", "M1", pd.Timestamp("2026-10-08"), 30]],
        columns=REFILL_COLUMNS,
    )
    out = run(refills=refills).loc["P1"]
    # 37 days between refills minus a 30-day supply = 7 days late
    assert out["refill_delay_days"] == pytest.approx(7.0)


def test_future_rows_do_not_change_features():
    future = pd.DataFrame(
        [["P1", "M1", AS_OF + pd.Timedelta(days=1), "MISSED", pd.NaT]],
        columns=LOG_COLUMNS,
    )
    base = run()
    with_future = run(logs=pd.concat([make_logs(), future], ignore_index=True))
    pd.testing.assert_frame_equal(base, with_future)


# ---------------------------------------------------------------- negative

@pytest.mark.negative
def test_empty_logs_gives_neutral_defaults():
    out = run(logs=pd.DataFrame(columns=LOG_COLUMNS))
    assert out.loc["P1", "has_history"] == 0
    assert out.loc["P1", "skip_ratio_30d"] == 0.0
    assert not out.isna().any().any()


@pytest.mark.negative
def test_everything_empty_returns_empty_frame():
    out = build_features(pd.DataFrame(columns=LOG_COLUMNS),
                         pd.DataFrame(columns=MEDICINE_COLUMNS),
                         pd.DataFrame(columns=REFILL_COLUMNS), AS_OF)
    assert out.empty
    assert list(out.columns) == FEATURE_COLUMNS


@pytest.mark.negative
def test_missing_log_column_raises_clear_error():
    with pytest.raises(ValueError, match="logs is missing"):
        run(logs=make_logs().drop(columns=["status"]))


@pytest.mark.negative
def test_missing_medicine_column_raises_clear_error():
    with pytest.raises(ValueError, match="medicines is missing"):
        run(meds=make_meds().drop(columns=["initial_stock"]))


@pytest.mark.negative
def test_missing_refill_column_raises_clear_error():
    with pytest.raises(ValueError, match="refills is missing"):
        run(refills=make_refills().drop(columns=["quantity"]))


@pytest.mark.negative
def test_rows_with_missing_scheduled_time_are_dropped():
    logs = make_logs()
    logs.loc[0, "scheduled_at"] = pd.NaT
    out = run(logs=logs).loc["P1"]
    assert out["skip_ratio_30d"] == pytest.approx(2 / 9)


@pytest.mark.negative
def test_unknown_status_rows_are_dropped_not_crashed():
    logs = make_logs()
    logs.loc[0, "status"] = "???"
    out = run(logs=logs).loc["P1"]
    assert out["skip_ratio_30d"] == pytest.approx(2 / 9)


@pytest.mark.negative
def test_lowercase_status_is_normalised():
    logs = make_logs()
    logs["status"] = logs["status"].str.lower()
    assert run(logs=logs).loc["P1", "skip_ratio_30d"] == pytest.approx(0.2)


@pytest.mark.negative
def test_unparseable_timestamp_strings_become_missing():
    logs = make_logs().astype({"scheduled_at": "object"})
    logs.loc[0, "scheduled_at"] = "not-a-date"
    out = run(logs=logs).loc["P1"]
    assert out["skip_ratio_30d"] == pytest.approx(2 / 9)


@pytest.mark.negative
def test_timezone_aware_timestamps_match_naive_wall_clock():
    logs = make_logs()
    aware = logs.copy()
    aware["scheduled_at"] = aware["scheduled_at"].dt.tz_localize("Asia/Kolkata")
    aware["taken_at"] = aware["taken_at"].dt.tz_localize("Asia/Kolkata")
    pd.testing.assert_frame_equal(run(logs=logs), run(logs=aware))


@pytest.mark.negative
def test_mixed_timezone_strings_do_not_crash():
    logs = make_logs()
    logs["scheduled_at"] = logs["scheduled_at"].astype(str)
    logs.loc[0, "scheduled_at"] = "2026-10-01 08:00:00+05:30"
    logs.loc[1, "scheduled_at"] = "2026-10-02 08:00:00+00:00"
    out = run(logs=logs)
    assert not out.isna().any().any()


@pytest.mark.negative
def test_tz_aware_as_of_is_accepted():
    out = build_features(make_logs(), make_meds(), make_refills(),
                         AS_OF.tz_localize("UTC"))
    assert out.loc["P1", "skip_ratio_30d"] == pytest.approx(0.2)


@pytest.mark.negative
def test_single_event_patient_has_zero_time_variability():
    out = run(logs=make_logs().head(1)).loc["P1"]
    assert out["dose_time_std_min"] == 0.0


@pytest.mark.negative
def test_duplicate_rows_are_collapsed():
    logs = pd.concat([make_logs(), make_logs()], ignore_index=True)
    pd.testing.assert_frame_equal(run(), run(logs=logs))


@pytest.mark.negative
def test_pending_only_patient_has_no_history():
    logs = make_logs()
    logs["status"] = "PENDING"
    assert run(logs=logs).loc["P1", "has_history"] == 0


@pytest.mark.negative
def test_zero_consumption_caps_days_of_stock():
    logs = make_logs()
    logs["status"] = "MISSED"
    logs["taken_at"] = pd.NaT
    out = run(logs=logs).loc["P1"]
    assert out["days_of_stock_left"] == 365.0
    assert out["stock_risk_flag"] == 0


@pytest.mark.negative
def test_taken_status_with_missing_taken_at_is_ignored_for_timing():
    logs = make_logs()
    logs["taken_at"] = pd.NaT
    out = run(logs=logs).loc["P1"]
    assert out["dose_time_std_min"] == 0.0


@pytest.mark.negative
def test_non_numeric_refill_quantity_is_ignored():
    refills = pd.DataFrame(
        [["P1", "M1", pd.Timestamp("2026-09-01"), "lots"]],
        columns=REFILL_COLUMNS,
    )
    out = run(refills=refills).loc["P1"]
    assert out["refill_delay_days"] == 0.0


@pytest.mark.negative
def test_refill_delay_does_not_mix_patients_sharing_a_medicine_id():
    meds = pd.DataFrame([["P1", "M1", 1, 10], ["P2", "M1", 2, 10]],
                        columns=MEDICINE_COLUMNS)
    refills = pd.DataFrame(
        [["P1", "M1", pd.Timestamp("2026-09-01"), 30],
         ["P1", "M1", pd.Timestamp("2026-10-08"), 30],
         ["P2", "M1", pd.Timestamp("2026-09-20"), 60],
         ["P2", "M1", pd.Timestamp("2026-10-02"), 60]],
        columns=REFILL_COLUMNS,
    )
    logs = pd.concat([make_logs(), make_logs().assign(patient_id="P2")],
                     ignore_index=True)
    together = build_features(logs, meds, refills, AS_OF)
    p1_alone = build_features(make_logs(), meds[meds.patient_id == "P1"],
                              refills[refills.patient_id == "P1"], AS_OF)
    assert together.loc["P1", "refill_delay_days"] == pytest.approx(7.0)
    assert together.loc["P2", "refill_delay_days"] == pytest.approx(0.0)
    assert (together.loc["P1", "refill_delay_days"]
            == p1_alone.loc["P1", "refill_delay_days"])
