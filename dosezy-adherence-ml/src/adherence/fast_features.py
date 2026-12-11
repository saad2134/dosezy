"""Low-latency single-patient feature extraction (pure Python, no pandas).

pandas has a large fixed cost on tiny tables, which alone can break the 20 ms
API budget. This module computes exactly the same features as
``features.build_features`` for one patient. tests/test_fast_features.py checks
that both paths agree, so ``features.py`` stays the reference for training.
"""

from __future__ import annotations

import math
from datetime import datetime, timedelta
from typing import Any, Iterable, Mapping

from .schema import (
    FEATURE_COLUMNS,
    LOW_STOCK_DAYS,
    MAX_STOCK_DAYS,
    NON_ADHERENT_STATUSES,
    TAKEN_STATUSES,
    VALID_STATUSES,
)


def _naive(value: Any) -> datetime | None:
    """Keep local wall-clock time and drop any timezone (same as features.py)."""
    if not isinstance(value, datetime):
        return None
    if value.tzinfo is not None:
        return value.replace(tzinfo=None)
    return value


def _num(value: Any) -> float | None:
    try:
        number = float(value)
    except (TypeError, ValueError):
        return None
    return None if math.isnan(number) else number


def _stock_features(medicines: Iterable[Mapping[str, Any]],
                    taken_30_by_medicine: Mapping[Any, int]) -> tuple[float, float]:
    """(days_of_stock_left, stock_risk_flag): the worst medicine decides."""
    latest: dict[Any, Mapping[str, Any]] = {}
    for medicine in medicines:
        latest[medicine.get("medicine_id")] = medicine  # last duplicate wins
    days_left = MAX_STOCK_DAYS
    risky = False
    for mid, medicine in latest.items():
        stock = _num(medicine.get("current_stock"))
        if stock is None:
            continue  # unknown stock is ignored
        stock = max(stock, 0.0)
        rate = taken_30_by_medicine.get(mid, 0) / 30.0
        if stock <= 0:
            days = 0.0
        elif rate <= 0:
            days = MAX_STOCK_DAYS
        else:
            days = min(stock / rate, MAX_STOCK_DAYS)
        threshold = _num(medicine.get("refill_threshold"))
        days_left = min(days_left, days)
        risky = risky or days < LOW_STOCK_DAYS or (
            threshold is not None and stock <= threshold)
    return days_left, float(risky)


def single_patient_features(events: Iterable[Mapping[str, Any]],
                            medicines: Iterable[Mapping[str, Any]],
                            as_of: datetime) -> dict[str, float]:
    """Return the FEATURE_COLUMNS values for one patient as of ``as_of``."""
    as_of_n = _naive(as_of)
    if as_of_n is None:
        raise ValueError("as_of must be a datetime")
    w7 = as_of_n - timedelta(days=7)
    w30 = as_of_n - timedelta(days=30)

    # Drop bad rows and duplicates (keep last), never look at the future.
    latest: dict[tuple[Any, datetime], tuple[str, datetime | None]] = {}
    for event in events:
        status = str(event.get("status", "")).strip().upper()
        scheduled = _naive(event.get("scheduled_at"))
        if status not in VALID_STATUSES or scheduled is None or scheduled >= as_of_n:
            continue
        latest[(event.get("medicine_id"), scheduled)] = (
            status, _naive(event.get("taken_at")))

    n7 = bad7 = n30 = bad30 = taken_30 = 0
    wk_n = wk_taken = we_n = we_taken = 0
    taken_30_by_medicine: dict[Any, int] = {}
    deltas: list[float] = []
    has_history = False
    for (medicine_id, scheduled), (status, taken_at) in latest.items():
        if status == "PENDING":
            continue
        has_history = True
        taken = status in TAKEN_STATUSES
        bad = status in NON_ADHERENT_STATUSES
        if scheduled >= w30:
            n30 += 1
            bad30 += bad
            taken_30 += taken
            if taken:
                taken_30_by_medicine[medicine_id] = (
                    taken_30_by_medicine.get(medicine_id, 0) + 1)
            if scheduled.weekday() >= 5:
                we_n += 1
                we_taken += taken
            else:
                wk_n += 1
                wk_taken += taken
            if taken and taken_at is not None:
                deltas.append((taken_at - scheduled).total_seconds() / 60.0)
        if scheduled >= w7:
            n7 += 1
            bad7 += bad

    if len(deltas) >= 2:
        mean = sum(deltas) / len(deltas)
        std = math.sqrt(sum((d - mean) ** 2 for d in deltas) / (len(deltas) - 1))
    else:
        std = 0.0
    delta_wk_we = (wk_taken / wk_n - we_taken / we_n) if wk_n and we_n else 0.0
    days_left, stock_flag = _stock_features(medicines, taken_30_by_medicine)

    features = {
        "skip_ratio_7d": bad7 / n7 if n7 else 0.0,
        "skip_ratio_30d": bad30 / n30 if n30 else 0.0,
        "dose_time_std_min": std,
        "depletion_rate_per_day": taken_30 / 30.0,
        "days_of_stock_left": days_left,
        "stock_risk_flag": stock_flag,
        "weekday_weekend_delta": delta_wk_we,
        "has_history": float(has_history),
    }
    return {name: float(features[name]) for name in FEATURE_COLUMNS}
