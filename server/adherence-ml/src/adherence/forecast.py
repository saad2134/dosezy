"""Observed-use stock forecast with JSON conformal residual multipliers."""
from __future__ import annotations

import hashlib
import json
import math
from collections import defaultdict
from datetime import date, timedelta
from pathlib import Path
from typing import Literal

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


def load_weights(path: Path = WEIGHTS) -> dict[str, float]:
    raw = path.read_bytes()
    expected = Path(str(path) + ".sha256").read_text(encoding="utf-8").strip()
    if hashlib.sha256(raw).hexdigest() != expected:
        raise ValueError("stock forecast weights failed SHA-256 verification")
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
    weights = {key: float(pooled[key]) for key in ("low", "high", "center")}
    weights["cold_start"] = COLD_START_SPREAD
    all_values = [float(v) for row in cohorts.values() for v in row.values()]
    all_values.extend(weights.values())
    if any(not math.isfinite(value) or value < 0 for value in all_values):
        raise ValueError("invalid stock forecast weight values")
    if weights["center"] == 0:
        raise ValueError("invalid stock forecast weight values")
    return weights


def _velocity(req: StockForecastRequest) -> tuple[float, bool, list[str]]:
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
        total = sum(value for key, value in by_day.items() if key >= start.isoformat())
        if total > 0:
            return total / days, True, []
        if req.planned_daily_amount is not None:
            return req.planned_daily_amount, False, [
                "No taken doses in the last 30 days; using planned daily amount "
                "with wider cold-start interval"]
        return 1.0, False, [
            "No taken doses in the last 30 days; wider cold-start interval used"]
    fallback = req.planned_daily_amount
    if fallback is None:
        fallback = sum(by_day.values()) / max(1, history_days) if by_day else 1.0
    if fallback <= 0:
        fallback = 1.0
    return fallback, False, ["Short dose history; wider cold-start interval used"]


def forecast(
    req: StockForecastRequest,
    weights: dict[str, float] | None = None,
) -> StockForecastResponse:
    model = weights if weights is not None else load_weights()
    velocity, has_history, warnings = _velocity(req)
    cap = float(MAX_HORIZON_DAYS)
    if req.currentStock == 0:
        p10 = p50 = p90 = 0.0
    else:
        center = req.currentStock / velocity * model.get("center", 1.0)
        low_margin = model["low"]
        high_margin = model["high"]
        if not has_history:
            cold_scale = model.get("cold_start", COLD_START_SPREAD)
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
    return StockForecastResponse(
        medicineId=req.medicineId, p10=p10, p50=p50, p90=p90,
        refill_by=req.asOf.date() + timedelta(days=refill_days), urgency=urgency,
        has_history=has_history,
        warnings=warnings,
    )
