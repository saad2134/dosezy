"""The fast path must agree with the pandas reference implementation."""

from datetime import datetime, timedelta, timezone

import pytest

from adherence.fast_features import single_patient_features
from adherence.features import FEATURE_COLUMNS, build_features
from adherence.simulate import CohortConfig, simulate_cohort

AS_OF = datetime(2026, 10, 11)


def _dt(value):
    return None if value != value else value.to_pydatetime(warn=False)


@pytest.fixture(scope="module")
def cohort():
    return simulate_cohort(CohortConfig(n_patients=25, history_days=45,
                                        label_days=7, seed=5))


def _records(df):
    out = []
    for row in df.to_dict("records"):
        out.append({k: (_dt(v) if k in ("scheduled_at", "taken_at", "refill_at")
                        else v) for k, v in row.items()})
    return out


def ev(day, status, minutes=0, mid="M1", hour=8):
    sched = datetime(2026, 10, 1, hour) + timedelta(days=day)
    taken = sched + timedelta(minutes=minutes) if status.startswith("TAKEN") else None
    return {"medicine_id": mid, "scheduled_at": sched, "status": status,
            "taken_at": taken}


MEDS = [{"medicine_id": "M1", "doses_per_day": 1, "initial_stock": 10}]


# ---------------------------------------------------------------- positive

def test_matches_pandas_reference_for_every_simulated_patient(cohort):
    logs, meds, refills, _, as_of = cohort
    reference = build_features(logs, meds, refills, as_of)
    for pid in reference.index:
        fast = single_patient_features(
            _records(logs[logs.patient_id == pid]),
            _records(meds[meds.patient_id == pid]),
            _records(refills[refills.patient_id == pid]),
            as_of.to_pydatetime(),
        )
        for name in FEATURE_COLUMNS:
            assert fast[name] == pytest.approx(reference.loc[pid, name],
                                               rel=1e-9, abs=1e-9), (pid, name)


# ---------------------------------------------------------------- negative

@pytest.mark.negative
def test_everything_empty_gives_neutral_defaults():
    out = single_patient_features([], [], [], AS_OF)
    assert out["has_history"] == 0.0
    assert out["days_of_stock_left"] == 365.0
    assert out["skip_ratio_30d"] == 0.0


@pytest.mark.negative
def test_timezone_aware_input_matches_naive_wall_clock():
    events = [ev(i, "TAKEN_ON_TIME", 10) for i in range(8)] + [ev(8, "MISSED")]
    ist = timezone(timedelta(hours=5, minutes=30))
    aware = [{**e, "scheduled_at": e["scheduled_at"].replace(tzinfo=ist),
              "taken_at": e["taken_at"].replace(tzinfo=ist) if e["taken_at"] else None}
             for e in events]
    assert (single_patient_features(events, MEDS, [], AS_OF)
            == single_patient_features(aware, MEDS, [], AS_OF.replace(tzinfo=ist)))


@pytest.mark.negative
def test_unknown_status_rows_are_ignored():
    events = [ev(0, "TAKEN_ON_TIME"), ev(1, "WHATEVER"), ev(2, "MISSED")]
    out = single_patient_features(events, MEDS, [], AS_OF)
    assert out["skip_ratio_30d"] == pytest.approx(0.5)


@pytest.mark.negative
def test_future_events_do_not_change_features():
    base = [ev(0, "TAKEN_ON_TIME"), ev(1, "MISSED")]
    future = [ev(20, "MISSED")]
    assert (single_patient_features(base, MEDS, [], AS_OF)
            == single_patient_features(base + future, MEDS, [], AS_OF))


@pytest.mark.negative
def test_duplicate_events_are_collapsed():
    events = [ev(0, "TAKEN_ON_TIME"), ev(1, "MISSED")]
    assert (single_patient_features(events, MEDS, [], AS_OF)
            == single_patient_features(events * 3, MEDS, [], AS_OF))


@pytest.mark.negative
def test_taken_without_timestamp_is_ignored_for_timing():
    events = [{**ev(i, "TAKEN_ON_TIME"), "taken_at": None} for i in range(5)]
    assert single_patient_features(events, MEDS, [], AS_OF)["dose_time_std_min"] == 0.0


@pytest.mark.negative
def test_event_missing_keys_does_not_crash():
    out = single_patient_features([{"medicine_id": "M1"}, {}], MEDS, [], AS_OF)
    assert out["has_history"] == 0.0


@pytest.mark.negative
@pytest.mark.parametrize("bad_qty", ["lots", float("nan"), None])
def test_non_numeric_refill_quantity_is_ignored(bad_qty):
    refills = [{"medicine_id": "M1", "refill_at": datetime(2026, 9, 1),
                "quantity": bad_qty}]
    assert single_patient_features([], MEDS, refills, AS_OF)["refill_delay_days"] == 0.0


@pytest.mark.negative
def test_refill_for_unknown_medicine_is_ignored():
    refills = [{"medicine_id": "X", "refill_at": datetime(2026, 9, 1), "quantity": 30},
               {"medicine_id": "X", "refill_at": datetime(2026, 10, 8), "quantity": 30}]
    assert single_patient_features([], MEDS, refills, AS_OF)["refill_delay_days"] == 0.0


@pytest.mark.negative
def test_as_of_must_be_a_datetime():
    with pytest.raises(ValueError):
        single_patient_features([], MEDS, [], "2026-10-11")  # type: ignore[arg-type]


@pytest.mark.negative
def test_mixed_timezone_offsets_match_pandas_path():
    """Both paths keep the written wall-clock time (no UTC conversion)."""
    import pandas as pd
    from adherence.schema import LOG_COLUMNS, MEDICINE_COLUMNS, REFILL_COLUMNS

    strings = ["2026-10-01T08:00:00+05:30", "2026-10-02T08:00:00+00:00",
               "2026-10-03T08:00:00-07:00", "2026-10-04T08:00:00"]
    statuses = ["TAKEN_ON_TIME", "MISSED", "TAKEN_LATE", "SKIPPED"]
    taken = ["2026-10-01T08:10:00+05:30", None, "2026-10-03T08:45:00-07:00", None]
    logs = pd.DataFrame({"patient_id": "P1", "medicine_id": "M1",
                         "scheduled_at": strings, "status": statuses,
                         "taken_at": taken})[LOG_COLUMNS]
    meds = pd.DataFrame([["P1", "M1", 1, 10]], columns=MEDICINE_COLUMNS)
    refills = pd.DataFrame(columns=REFILL_COLUMNS)
    reference = build_features(logs, meds, refills, AS_OF)

    events = [{"medicine_id": "M1", "scheduled_at": datetime.fromisoformat(s),
               "status": st, "taken_at": datetime.fromisoformat(t) if t else None}
              for s, st, t in zip(strings, statuses, taken)]
    fast = single_patient_features(events, MEDS, [], AS_OF)
    for name in FEATURE_COLUMNS:
        assert fast[name] == pytest.approx(reference.loc["P1", name]), name
