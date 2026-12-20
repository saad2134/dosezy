"""Observed-use stock forecast with JSON conformal residual multipliers."""
from __future__ import annotations

import hashlib
import json
import math
from collections import defaultdict
from datetime import timedelta
from pathlib import Path
from typing import Literal

from .schema import StockForecastRequest, StockForecastResponse

WEIGHTS = Path(__file__).resolve().parents[2] / "models" / "stock_forecast_weights.json"


def load_weights(path: Path = WEIGHTS) -> dict[str, float]:
    raw = path.read_bytes()
    expected = Path(str(path) + ".sha256").read_text(encoding="utf-8").strip()
    if hashlib.sha256(raw).hexdigest() != expected:
        raise ValueError("stock forecast weights failed SHA-256 verification")
    obj = json.loads(raw)
    if not isinstance(obj, dict) or set(obj) != {"cohorts", "method"}:
        raise ValueError("invalid stock forecast weights")
    cohorts = obj["cohorts"]
    if obj["method"] != "split_conformal_v1" or not isinstance(cohorts, dict):
        raise ValueError("invalid stock forecast weights")
    if set(cohorts) != {"regular", "high-skip", "fractional-dose", "PRN-heavy"}:
        raise ValueError("invalid stock forecast weights")
    if any(not isinstance(values, dict) or set(values) != {"center", "low", "high"}
           for values in cohorts.values()):
        raise ValueError("invalid stock forecast weights")
    weights = {key: sum(float(row[key]) for row in cohorts.values()) / len(cohorts)
               for key in ("low", "high", "center")}
    weights["cold_start"] = 1.0
    if any(not math.isfinite(value) or value < 0 for value in weights.values()):
        raise ValueError("invalid stock forecast weight values")
    if weights["center"] == 0:
        raise ValueError("invalid stock forecast weight values")
    if any(not math.isfinite(value) or value < 0 for value in weights.values()):
        raise ValueError("invalid stock forecast weight values")
    return weights


def _velocity(req: StockForecastRequest) -> tuple[float, bool]:
    by_day: dict[str, float] = defaultdict(float)
    for item in req.doses:
        if item.day > req.asOf:
            raise ValueError("dose day cannot be after asOf")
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
        return total / days, True
    fallback = req.planned_daily_amount
    if fallback is None:
        fallback = sum(by_day.values()) / max(1, history_days) if by_day else 1.0
    return fallback, False


def forecast(
    req: StockForecastRequest,
    weights: dict[str, float] | None = None,
) -> StockForecastResponse:
    model = weights if weights is not None else load_weights()
    velocity, has_history = _velocity(req)
    if req.currentStock == 0:
        p10 = p50 = p90 = 0.0
    else:
        center = req.currentStock / max(velocity, 1e-9) * model.get("center", 1.0)
        spread = 0.25 if has_history else model["cold_start"]
        p10 = max(0.0, center * (1 - spread * model["low"]))
        p50 = center
        p90 = center * (1 + spread * model["high"])
    p10, p50, p90 = sorted((round(p10, 2), round(p50, 2), round(p90, 2)))
    margin = p90 - p50
    refill_days = max(0, math.floor(p10 - req.lead_time_days - margin))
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
        warnings=[] if has_history else ["Short dose history; wider cold-start interval used"],
    )
