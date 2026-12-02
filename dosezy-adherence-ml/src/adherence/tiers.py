"""Task 5.3: risk tiers, adaptive reminders and caregiver escalation."""

from __future__ import annotations

import math
from dataclasses import dataclass, field
from typing import Any, Mapping

LOW_MAX = 0.3   # below this: Low
HIGH_MIN = 0.7  # above this: High; 0.3 to 0.7 inclusive is Moderate
SNOOZE_OPTIONS = (5, 10, 15, 20, 30)  # minutes, as offered by the app
HIGH_PUSH_OFFSETS_MIN = (5, 15, 30)


def validate_probability(p: float) -> float:
    if isinstance(p, bool) or not isinstance(p, (int, float)):
        raise ValueError(f"probability must be a number, got {type(p).__name__}")
    if math.isnan(p) or not 0.0 <= p <= 1.0:
        raise ValueError(f"probability must be within [0, 1], got {p}")
    return float(p)


def risk_tier(p: float) -> str:
    p = validate_probability(p)
    if p < LOW_MAX:
        return "Low"
    if p > HIGH_MIN:
        return "High"
    return "Moderate"


def recommend_snooze(tier: str, current_min: int) -> int:
    """Shorten the snooze interval for riskier patients, never lengthen it."""
    if current_min not in SNOOZE_OPTIONS:
        raise ValueError(f"snooze must be one of {SNOOZE_OPTIONS}, got {current_min}")
    if tier == "High":
        return min(current_min, 5)
    if tier == "Moderate":
        return min(current_min, 10)
    if tier == "Low":
        return current_min
    raise ValueError(f"unknown tier: {tier}")


def _reasons(features: Mapping[str, float]) -> list[str]:
    """Human-readable reasons for an alert. Never empty."""
    reasons = []
    if features.get("skip_ratio_7d", 0) >= 0.3:
        reasons.append(f"{features['skip_ratio_7d']:.0%} of doses skipped or missed "
                       "in the last 7 days")
    if features.get("skip_ratio_30d", 0) >= 0.3:
        reasons.append(f"{features['skip_ratio_30d']:.0%} of doses skipped or missed "
                       "in the last 30 days")
    if features.get("dose_time_std_min", 0) >= 45:
        reasons.append("Dose times vary widely from the scheduled alarm")
    if features.get("refill_delay_days", 0) >= 3:
        reasons.append(f"Refills arrive about {features['refill_delay_days']:.0f} "
                       "days late")
    if features.get("stock_risk_flag", 0) >= 1:
        reasons.append("Medicine stock is nearly out")
    if features.get("weekday_weekend_delta", 0) >= 0.15:
        reasons.append("Weekend adherence is lower than weekdays")
    if not reasons:
        reasons.append("Overall adherence pattern indicates a high risk of missed doses")
    return reasons


@dataclass
class AlertPlan:
    tier: str
    recommended_snooze_min: int
    caregiver_alert: dict[str, Any] | None = None
    push_schedule_offsets_min: list[int] = field(default_factory=list)


def build_alert_plan(patient_id: str, probability: float, current_snooze_min: int,
                     features: Mapping[str, float], has_history: bool) -> AlertPlan:
    """Translate a calibrated probability into reminders and escalation.

    Escalation needs real history: with no logs the score is not reliable, so we
    never page a caregiver on it. Payloads carry no medicine names (privacy).
    """
    tier = risk_tier(probability)
    plan = AlertPlan(tier, recommend_snooze(tier, current_snooze_min))
    if tier == "High" and has_history:
        plan.push_schedule_offsets_min = list(HIGH_PUSH_OFFSETS_MIN)
        plan.caregiver_alert = {
            "patient_id": patient_id,
            "risk_probability": round(float(probability), 4),
            "risk_tier": tier,
            "priority": "high",
            "message": "High risk of missed doses. Please check in with the patient.",
            "reasons": _reasons(features),
        }
    return plan
