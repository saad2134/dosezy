"""Observed-use stock forecast with JSON conformal residual multipliers."""
from __future__ import annotations

import hashlib
import json
import math
from collections import defaultdict
from datetime import date, timedelta
from pathlib import Path
from typing import Any, Literal

from .schema import StockForecastRequest, StockForecastResponse

WEIGHTS = Path(__file__).resolve().parents[2] / "models" / "stock_forecast_weights.json"
# Maximum forecast horizon (days), matching schema.MAX_STOCK_DAYS and preventing
# timedelta overflow during refill_by date arithmetic.
MAX_HORIZON_DAYS = 365
# Multiplier applied to calibrated margins only on the cold-start path so short
# or zero-taken histories produce wider intervals than observed histories.
COLD_START_SPREAD = 1.5
_COHORT_NAMES = frozenset({"regular", "high-skip", "fractional-dose", "PRN-heavy"})
_WEIGHT_KEYS = frozenset({"center", "low", "high"})


def load_weights(
    path: Path = WEIGHTS,
    expected_sha256: str | None = None,
) -> dict[str, Any]:
    raw = path.read_bytes()
    digest = hashlib.sha256(raw).hexdigest()
    expected = Path(str(path) + ".sha256").read_text(encoding="utf-8").strip()
    if digest != expected:
        raise ValueError("stock forecast weights failed SHA-256 verification")
    if expected_sha256 is not None and digest != expected_sha256.strip().lower():
        raise ValueError("stock forecast weights do not match pinned SHA-256")
    obj = json.loads(raw)
    if not isinstance(obj, dict) or set(obj) != {"cohorts", "method", "pooled"}:
        raise ValueError("invalid stock forecast weights")
    cohorts = obj["cohorts"]
    pooled = obj["pooled"]
    if obj["method"] != "split_conformal_v1" or not isinstance(cohorts, dict):
        raise ValueError("invalid stock forecast weights")
    if set(cohorts) != _COHORT_NAMES:
        raise ValueError("invalid stock forecast weights")
    if any(not isinstance(values, dict) or set(values) != _WEIGHT_KEYS
           for values in cohorts.values()):
        raise ValueError("invalid stock forecast weights")
    if not isinstance(pooled, dict) or set(pooled) != _WEIGHT_KEYS:
        raise ValueError("invalid stock forecast weights")
    parsed_cohorts: dict[str, dict[str, float]] = {
        name: {key: float(row[key]) for key in ("low", "high", "center")}
        for name, row in cohorts.items()
    }
    weights: dict[str, Any] = {key: float(pooled[key]) for key in ("low", "high", "center")}
    weights["cold_start"] = COLD_START_SPREAD
    all_values = [val for row in parsed_cohorts.values() for val in row.values()]
    all_values.extend([weights["low"], weights["high"], weights["center"], weights["cold_start"]])
    if any(not math.isfinite(value) or value < 0 for value in all_values):
        raise ValueError("invalid stock forecast weight values")
    if weights["center"] == 0 or any(row["center"] == 0 for row in parsed_cohorts.values()):
        raise ValueError("invalid stock forecast weight values")
    weights["cohorts"] = parsed_cohorts
    weights["sha256"] = digest
    return weights


def classify_regime(daily_totals: list[float]) -> str:
    """Route a daily-total window into a volatility regime from observed data only.

    Uses skip/zero frequency and positive-dose coefficient of variation rather
    than any client-supplied cohort label.
    """
    if not daily_totals:
        return "pooled"
    zeros = sum(1 for value in daily_totals if value <= 0.0)
    zero_ratio = zeros / len(daily_totals)
    positive = [value for value in daily_totals if value > 0.0]
    if not positive:
        return "pooled"
    mean_pos = sum(positive) / len(positive)
    variance = sum((value - mean_pos) ** 2 for value in positive) / len(positive)
    cv_pos = math.sqrt(variance) / mean_pos if mean_pos > 0 else 0.0
    if zero_ratio >= 0.65 or (zero_ratio >= 0.30 and cv_pos >= 0.25):
        return "PRN-heavy"
    if zero_ratio >= 0.15:
        return "high-skip"
    if cv_pos >= 0.10 or any(value != round(value) for value in positive):
        return "fractional-dose"
    return "regular"


def _velocity(req: StockForecastRequest) -> tuple[float, bool, list[str], str]:
    by_day: dict[str, float] = defaultdict(float)
    for item in req.doses:
        if item.status.startswith("TAKEN_"):
            by_day[item.day.date().isoformat()] += item.amount
    first_day = min((item.day.date() for item in req.doses), default=req.asOf.date())
    history_days = max(0, (req.asOf.date() - first_day).days + 1)
    enough = len(req.doses) >= 5 and history_days >= 7
    if enough:
        # Daily totals include zero-use missed/skipped days. A recent 30-day
        # window makes skip streaks and intermittent PRN bursts visible.
        days = min(history_days, 30)
        start = req.asOf.date() - timedelta(days=days - 1)
        daily_totals = [
            by_day.get((start + timedelta(days=offset)).isoformat(), 0.0)
            for offset in range(days)
        ]
        total = sum(daily_totals)
        if total > 0:
            return total / days, True, [], classify_regime(daily_totals)
        if req.planned_daily_amount is not None:
            return req.planned_daily_amount, False, [
                "No taken doses in the last 30 days; using planned daily amount "
                "with wider cold-start interval"], "pooled"
        return 1.0, False, [
            "No taken doses in the last 30 days; wider cold-start interval used"], "pooled"
    fallback = req.planned_daily_amount
    if fallback is None:
        fallback = sum(by_day.values()) / max(1, history_days) if by_day else 1.0
    if fallback <= 0:
        fallback = 1.0
    return fallback, False, ["Short dose history; wider cold-start interval used"], "pooled"


def _select_params(model: dict[str, Any], regime: str, has_history: bool) -> dict[str, float]:
    cohorts = model.get("cohorts")
    if has_history and isinstance(cohorts, dict) and regime in cohorts:
        selected = cohorts[regime]
        return {
            "center": float(selected.get("center", 1.0)),
            "low": float(selected["low"]),
            "high": float(selected["high"]),
        }
    return {
        "center": float(model.get("center", 1.0)),
        "low": float(model["low"]),
        "high": float(model["high"]),
    }


def forecast_with_regime(
    req: StockForecastRequest,
    weights: dict[str, Any] | None = None,
) -> tuple[StockForecastResponse, str]:
    model = weights if weights is not None else load_weights()
    velocity, has_history, warnings, regime = _velocity(req)
    cap = float(MAX_HORIZON_DAYS)
    if req.currentStock == 0:
        p10 = p50 = p90 = 0.0
    else:
        params = _select_params(model, regime, has_history)
        center = req.currentStock / velocity * params["center"]
        low_margin = params["low"]
        high_margin = params["high"]
        if not has_history:
            cold_scale = float(model.get("cold_start", COLD_START_SPREAD))
            low_margin *= cold_scale
            high_margin *= cold_scale
        p10 = min(cap, max(0.0, center * (1 - low_margin)))
        p50 = min(cap, max(0.0, center))
        p90 = min(cap, max(0.0, center * (1 + high_margin)))
    p10, p50, p90 = sorted((round(p10, 2), round(p50, 2), round(p90, 2)))
    margin = p90 - p50
    raw_refill_days = max(0, math.floor(p10 - req.lead_time_days - margin))
    max_date_delta = (date.max - req.asOf.date()).days
    refill_days = min(MAX_HORIZON_DAYS, max_date_delta, raw_refill_days)
    urgency: Literal["LOW", "MEDIUM", "HIGH", "CRITICAL"] = (
        "CRITICAL" if p10 <= req.lead_time_days
        else "HIGH" if p50 <= req.lead_time_days + 2
        else "MEDIUM" if p50 <= req.lead_time_days + 7
        else "LOW"
    )
    response = StockForecastResponse(
        medicineId=req.medicineId, p10=p10, p50=p50, p90=p90,
        refill_by=req.asOf.date() + timedelta(days=refill_days), urgency=urgency,
        has_history=has_history,
        warnings=warnings,
    )
    return response, regime


def forecast(
    req: StockForecastRequest,
    weights: dict[str, Any] | None = None,
) -> StockForecastResponse:
    response, _ = forecast_with_regime(req, weights)
    return response
