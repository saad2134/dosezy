"""Tests for the pandas reference feature pipeline (positive and negative)."""

import numpy as np
import pandas as pd
import pytest

from adherence.features import FEATURE_COLUMNS, build_features
from adherence.schema import LOG_COLUMNS, MEDICINE_COLUMNS

AS_OF = pd.Timestamp("2026-10-11 00:00:00")
DELTAS = [0, 10, 20, 0, 10, 20, 0, 10]  # minutes late for the 8 taken doses


def make_logs(patient="P1", medicine="M1") -> pd.DataFrame:
    rows = []
    for i in range(10):  # 2026-10-01 (Thu) .. 2026-10-10 (Sat)
        sched = pd.Timestamp("2026-10-01 08:00") + pd.Timedelta(days=i)
        if i < 8:
            status, taken = "TAKEN_ON_TIME", sched + pd.Timedelta(minutes=DELTAS[i])
        elif i == 8:
            status, taken = "MISSED", pd.NaT
        else:
            status, taken = "SKIPPED", pd.NaT
        rows.append([patient, medicine, sched, status, taken])
    return pd.DataFrame(rows, columns=LOG_COLUMNS)


def make_meds(stock=10.0, threshold=3.0, patient="P1", medicine="M1") -> pd.DataFrame:
    return pd.DataFrame([[patient, medicine, 1, stock, threshold]],
                        columns=MEDICINE_COLUMNS)


def run(logs=None, meds=None) -> pd.DataFrame:
    return build_features(make_logs() if logs is None else logs,
                          make_meds() if meds is None else meds, AS_OF)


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
    assert run().loc["P1", "dose_time_std_min"] == pytest.approx(np.std(DELTAS, ddof=1))


def test_weekday_weekend_delta():
    assert run().loc["P1", "weekday_weekend_delta"] == pytest.approx(6 / 7 - 2 / 3)


def test_days_of_stock_left_uses_current_stock():
    out = run().loc["P1"]
    # 10 units left; 8 doses taken in 30 days -> 8/30 per day
    assert out["days_of_stock_left"] == pytest.approx(10 / (8 / 30))
    assert out["stock_risk_flag"] == 0


def test_stock_at_refill_threshold_raises_flag():
    out = run(meds=make_meds(stock=3.0, threshold=3.0)).loc["P1"]
    assert out["stock_risk_flag"] == 1


def test_worst_medicine_decides_stock_features():
    logs = pd.concat([make_logs(medicine="M1"), make_logs(medicine="M2")],
                     ignore_index=True)
    meds = pd.concat([make_meds(stock=100.0, medicine="M1"),
                      make_meds(stock=0.5, threshold=0.0, medicine="M2")],
                     ignore_index=True)
    out = run(logs=logs, meds=meds).loc["P1"]
    assert out["days_of_stock_left"] == pytest.approx(0.5 / (8 / 30))
    assert out["stock_risk_flag"] == 1


def test_future_rows_do_not_change_features():
    future = pd.DataFrame(
        [["P1", "M1", AS_OF + pd.Timedelta(days=1), "MISSED", pd.NaT]],
        columns=LOG_COLUMNS,
    )
    pd.testing.assert_frame_equal(
        run(), run(logs=pd.concat([make_logs(), future], ignore_index=True)))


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
                         pd.DataFrame(columns=MEDICINE_COLUMNS), AS_OF)
    assert out.empty
    assert list(out.columns) == FEATURE_COLUMNS


@pytest.mark.negative
def test_missing_log_column_raises_clear_error():
    with pytest.raises(ValueError, match="logs is missing"):
        run(logs=make_logs().drop(columns=["status"]))


@pytest.mark.negative
def test_missing_medicine_column_raises_clear_error():
    with pytest.raises(ValueError, match="medicines is missing"):
        run(meds=make_meds().drop(columns=["current_stock"]))


@pytest.mark.negative
def test_rows_with_missing_scheduled_time_are_dropped():
    logs = make_logs()
    logs.loc[0, "scheduled_at"] = pd.NaT
    assert run(logs=logs).loc["P1", "skip_ratio_30d"] == pytest.approx(2 / 9)


@pytest.mark.negative
def test_unknown_status_rows_are_dropped_not_crashed():
    logs = make_logs()
    logs.loc[0, "status"] = "???"
    assert run(logs=logs).loc["P1", "skip_ratio_30d"] == pytest.approx(2 / 9)


@pytest.mark.negative
def test_lowercase_status_is_normalised():
    logs = make_logs()
    logs["status"] = logs["status"].str.lower()
    assert run(logs=logs).loc["P1", "skip_ratio_30d"] == pytest.approx(0.2)


@pytest.mark.negative
def test_unparseable_timestamp_strings_become_missing():
    logs = make_logs().astype({"scheduled_at": "object"})
    logs.loc[0, "scheduled_at"] = "not-a-date"
    assert run(logs=logs).loc["P1", "skip_ratio_30d"] == pytest.approx(2 / 9)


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
    assert not run(logs=logs).isna().any().any()


@pytest.mark.negative
def test_tz_aware_as_of_is_accepted():
    out = build_features(make_logs(), make_meds(), AS_OF.tz_localize("UTC"))
    assert out.loc["P1", "skip_ratio_30d"] == pytest.approx(0.2)


@pytest.mark.negative
def test_single_event_patient_has_zero_time_variability():
    assert run(logs=make_logs().head(1)).loc["P1", "dose_time_std_min"] == 0.0


@pytest.mark.negative
def test_duplicate_rows_are_collapsed():
    pd.testing.assert_frame_equal(
        run(), run(logs=pd.concat([make_logs(), make_logs()], ignore_index=True)))


@pytest.mark.negative
def test_pending_only_patient_has_no_history():
    logs = make_logs()
    logs["status"] = "PENDING"
    assert run(logs=logs).loc["P1", "has_history"] == 0


@pytest.mark.negative
def test_zero_consumption_with_stock_is_not_flagged():
    logs = make_logs()
    logs["status"] = "MISSED"
    logs["taken_at"] = pd.NaT
    out = run(logs=logs).loc["P1"]
    assert out["days_of_stock_left"] == 365.0
    assert out["stock_risk_flag"] == 0


@pytest.mark.negative
def test_out_of_stock_means_zero_days_and_flag():
    out = run(meds=make_meds(stock=0.0, threshold=None)).loc["P1"]
    assert out["days_of_stock_left"] == 0.0
    assert out["stock_risk_flag"] == 1


@pytest.mark.negative
def test_unknown_or_non_numeric_stock_is_ignored():
    for bad in (None, "lots", float("nan")):
        out = run(meds=make_meds(stock=bad)).loc["P1"]
        assert out["days_of_stock_left"] == 365.0
        assert out["stock_risk_flag"] == 0


@pytest.mark.negative
def test_taken_status_with_missing_taken_at_is_ignored_for_timing():
    logs = make_logs()
    logs["taken_at"] = pd.NaT
    assert run(logs=logs).loc["P1", "dose_time_std_min"] == 0.0


@pytest.mark.negative
def test_patients_sharing_a_medicine_id_are_never_mixed():
    logs = pd.concat([make_logs("P1"), make_logs("P2")], ignore_index=True)
    meds = pd.concat([make_meds(stock=100.0, patient="P1"),
                      make_meds(stock=0.5, threshold=0.0, patient="P2")],
                     ignore_index=True)
    together = build_features(logs, meds, AS_OF)
    alone = build_features(make_logs("P2"), make_meds(stock=0.5, threshold=0.0,
                                                      patient="P2"), AS_OF)
    assert together.loc["P1", "stock_risk_flag"] == 0
    assert together.loc["P2", "stock_risk_flag"] == 1
    pd.testing.assert_series_equal(together.loc["P2"], alone.loc["P2"])
