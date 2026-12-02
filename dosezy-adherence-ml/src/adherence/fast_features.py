"""Low-latency single-patient feature extraction (pure Python, no pandas).

pandas costs ~25 ms per call on a tiny frame, which alone breaks the 20 ms API
budget. This module computes exactly the same features as
``features.build_features`` for one patient. tests/test_fast_features.py checks
that both paths agree on simulated patients, so ``features.py`` stays the
reference implementation used for training.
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


def _refill_delay(refills: Iterable[Mapping[str, Any]],
                  doses_per_day: Mapping[Any, float], as_of: datetime) -> float:
    by_medicine: dict[Any, list[tuple[datetime, float]]] = {}
    for refill in refills:
        at = _naive(refill.get("refill_at"))
        qty = _num(refill.get("quantity"))
        mid = refill.get("medicine_id")
        if at is None or qty is None or at >= as_of:
            continue
        if doses_per_day.get(mid, 0) <= 0:
            continue
        by_medicine.setdefault(mid, []).append((at, qty))
    delays: list[float] = []
    for mid, items in by_medicine.items():
        items.sort()
        for prev, cur in zip(items, items[1:]):
            gap_days = (cur[0] - prev[0]).total_seconds() / 86400
            supply_days = prev[1] / doses_per_day[mid]
            delays.append(max(0.0, gap_days - supply_days))
    return sum(delays) / len(delays) if delays else 0.0


def single_patient_features(events: Iterable[Mapping[str, Any]],
                            medicines: Iterable[Mapping[str, Any]],
                            refills: Iterable[Mapping[str, Any]],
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

    n7 = bad7 = n30 = bad30 = taken_30 = taken_all = 0
    wk_n = wk_taken = we_n = we_taken = 0
    deltas: list[float] = []
    has_history = False
    for (_, scheduled), (status, taken_at) in latest.items():
        if status == "PENDING":
            continue
        has_history = True
        taken = status in TAKEN_STATUSES
        bad = status in NON_ADHERENT_STATUSES
        taken_all += taken
        if scheduled >= w30:
            n30 += 1
            bad30 += bad
            taken_30 += taken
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

    medicine_list = list(medicines)
    refill_list = list(refills)
    doses_per_day = {m.get("medicine_id"): (_num(m.get("doses_per_day")) or 0.0)
                     for m in medicine_list}
    stock = sum(_num(m.get("initial_stock")) or 0.0 for m in medicine_list)
    for refill in refill_list:
        at = _naive(refill.get("refill_at"))
        qty = _num(refill.get("quantity"))
        if at is not None and qty is not None and at < as_of_n:
            stock += qty
    stock = max(stock - taken_all, 0.0)
    rate = taken_30 / 30.0
    days_left = min(stock / rate, MAX_STOCK_DAYS) if rate > 0 else MAX_STOCK_DAYS

    features = {
        "skip_ratio_7d": bad7 / n7 if n7 else 0.0,
        "skip_ratio_30d": bad30 / n30 if n30 else 0.0,
        "dose_time_std_min": std,
        "depletion_rate_per_day": rate,
        "days_of_stock_left": days_left,
        "refill_delay_days": _refill_delay(refill_list, doses_per_day, as_of_n),
        "stock_risk_flag": float(days_left < LOW_STOCK_DAYS),
        "weekday_weekend_delta": delta_wk_we,
        "has_history": float(has_history),
    }
    return {name: float(features[name]) for name in FEATURE_COLUMNS}
