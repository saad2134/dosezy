"""Tests for Task 5.3 risk tiers, adaptive snooze and caregiver escalation."""

import math

import pytest

from adherence.tiers import (
    HIGH_PUSH_OFFSETS_MIN,
    build_alert_plan,
    recommend_snooze,
    risk_tier,
)

HIGH_RISK_FEATURES = {"skip_ratio_7d": 0.6, "dose_time_std_min": 80.0,
                      "stock_risk_flag": 1.0, "weekday_weekend_delta": 0.3}


# ---------------------------------------------------------------- positive

@pytest.mark.parametrize("p, tier", [
    (0.0, "Low"), (0.29, "Low"), (0.3, "Moderate"), (0.5, "Moderate"),
    (0.7, "Moderate"), (0.71, "High"), (1.0, "High"),
])
def test_tier_boundaries(p, tier):
    assert risk_tier(p) == tier


def test_snooze_is_shortened_for_risky_patients():
    assert recommend_snooze("High", 15) == 5
    assert recommend_snooze("Moderate", 15) == 10
    assert recommend_snooze("Low", 15) == 15


def test_snooze_is_never_lengthened():
    assert recommend_snooze("High", 5) == 5
    assert recommend_snooze("Moderate", 5) == 5


def test_high_risk_plan_escalates_to_caregiver():
    plan = build_alert_plan("P1", 0.91, 15, HIGH_RISK_FEATURES, True)
    assert plan.tier == "High"
    assert plan.recommended_snooze_min == 5
    assert plan.push_schedule_offsets_min == list(HIGH_PUSH_OFFSETS_MIN)
    alert = plan.caregiver_alert
    assert alert is not None
    assert alert["patient_id"] == "P1" and alert["priority"] == "high"
    assert len(alert["reasons"]) == 4


def test_low_risk_plan_has_no_escalation():
    plan = build_alert_plan("P1", 0.1, 15, {}, True)
    assert plan.caregiver_alert is None
    assert plan.push_schedule_offsets_min == []
    assert plan.recommended_snooze_min == 15


def test_alert_payload_has_no_medicine_details():
    alert = build_alert_plan("P1", 0.9, 15, HIGH_RISK_FEATURES, True).caregiver_alert
    assert alert is not None
    assert set(alert) == {"patient_id", "risk_probability", "risk_tier",
                          "priority", "message", "reasons"}


# ---------------------------------------------------------------- negative

@pytest.mark.negative
@pytest.mark.parametrize("bad", [float("nan"), float("inf"), -0.01, 1.01, -5])
def test_invalid_probability_is_rejected(bad):
    with pytest.raises(ValueError):
        risk_tier(bad)


@pytest.mark.negative
@pytest.mark.parametrize("bad", ["0.5", None, True, [0.5]])
def test_non_numeric_probability_is_rejected(bad):
    with pytest.raises(ValueError):
        risk_tier(bad)


@pytest.mark.negative
def test_unsupported_snooze_value_is_rejected():
    with pytest.raises(ValueError):
        recommend_snooze("High", 7)


@pytest.mark.negative
def test_unknown_tier_is_rejected():
    with pytest.raises(ValueError):
        recommend_snooze("Critical", 15)


@pytest.mark.negative
def test_high_probability_without_history_never_pages_caregiver():
    plan = build_alert_plan("P1", 0.95, 15, {}, has_history=False)
    assert plan.tier == "High"
    assert plan.caregiver_alert is None
    assert plan.push_schedule_offsets_min == []


@pytest.mark.negative
def test_nan_probability_in_plan_raises():
    with pytest.raises(ValueError):
        build_alert_plan("P1", math.nan, 15, {}, True)


@pytest.mark.negative
def test_high_risk_alert_never_has_empty_reasons():
    alert = build_alert_plan("P1", 0.95, 15, {}, True).caregiver_alert
    assert alert is not None and len(alert["reasons"]) >= 1


@pytest.mark.negative
def test_thirty_day_skips_and_refill_delay_are_reported():
    features = {"skip_ratio_30d": 0.5, "refill_delay_days": 6.0}
    alert = build_alert_plan("P1", 0.9, 15, features, True).caregiver_alert
    assert alert is not None
    text = " ".join(alert["reasons"])
    assert "30 days" in text and "late" in text
