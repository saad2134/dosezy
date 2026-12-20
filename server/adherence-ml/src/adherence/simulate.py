"""Synthetic patient cohort generator.

There is no real patient data (the app is offline-first and private), so the
model is trained on simulated cohorts. The generating process is documented in
docs/adr/0001-simulated-cohorts.md. Reported metrics depend on how noisy this
generator is, so the noise settings are explicit parameters.
"""

from __future__ import annotations

from dataclasses import dataclass
from typing import Any

import numpy as np
import pandas as pd

from .schema import LOG_COLUMNS, MEDICINE_COLUMNS


@dataclass(frozen=True)
class CohortConfig:
    n_patients: int = 400
    history_days: int = 60
    label_days: int = 14  # future window used to define the target
    noise: float = 1.0  # multiplies per-dose randomness; higher = harder task
    seed: int = 42


def _sigmoid(x: float) -> float:
    return float(1.0 / (1.0 + np.exp(-x)))


def simulate_cohort(config: CohortConfig = CohortConfig()):
    """Return (logs, medicines, labels, as_of).

    ``medicines`` carries the stock level at ``as_of`` (currentStock) and a
    refill threshold, like the real Medicine model. There is no refill log in
    the cloud schema, so refills only exist inside the simulation to move stock.

    History covers [as_of - history_days, as_of). The label is 1 when the
    patient's non-adherence rate in the following `label_days` exceeds 25%.
    """
    rng = np.random.default_rng(config.seed)
    as_of = pd.Timestamp("2026-10-01 00:00:00")
    start = as_of - pd.Timedelta(days=config.history_days)
    end = as_of + pd.Timedelta(days=config.label_days)

    log_rows: list[dict[str, Any]] = []
    med_rows: list[dict[str, Any]] = []
    labels: list[dict[str, Any]] = []

    for p in range(config.n_patients):
        pid = f"P{p:04d}"
        # Latent traits drive both history and future behaviour.
        reliability = rng.normal(0.0, 1.0)  # higher = more adherent
        weekend_drop = abs(rng.normal(0.0, 0.8))
        time_sd = float(np.clip(rng.gamma(2.0, 12.0), 3.0, 120.0))  # minutes
        n_meds = int(rng.integers(1, 4))

        window_total = 0
        window_bad = 0

        for m in range(n_meds):
            mid = f"{pid}-M{m}"
            per_day = int(rng.integers(1, 4))
            base_hours = sorted(rng.choice([7, 9, 13, 18, 21], per_day, replace=False))
            initial_stock = int(rng.integers(5, 60))
            taken_count = 0

            day = start.normalize()
            while day < end:
                weekend = day.day_of_week >= 5
                for h in base_hours:
                    sched = day + pd.Timedelta(hours=int(h))
                    logit = 1.9 + 1.3 * reliability - (weekend_drop if weekend else 0.0)
                    logit += rng.normal(0.0, 0.9 * config.noise)
                    ok = rng.random() < _sigmoid(logit)
                    if sched >= as_of:
                        window_total += 1
                        if not ok:
                            window_bad += 1
                        continue  # future: only counts toward the label
                    taken: pd.Timestamp | None
                    if ok:
                        delay = rng.normal(5.0, time_sd * config.noise)
                        taken = sched + pd.Timedelta(minutes=float(delay))
                        status = "TAKEN_ON_TIME" if abs(delay) <= 30 else "TAKEN_LATE"
                        taken_count += 1
                    else:
                        taken = None
                        status = "SKIPPED" if rng.random() < 0.4 else "MISSED"
                    log_rows.append({
                        "patient_id": pid, "medicine_id": mid, "scheduled_at": sched,
                        "status": status, "taken_at": taken,
                    })
                day += pd.Timedelta(days=1)

            # Refills (inside the simulation only): roughly every 30 days, later
            # for unreliable patients. They move the stock level at as_of.
            qty = 30 * per_day
            refilled = 0
            t = start + pd.Timedelta(days=float(rng.integers(5, 25)))
            while t < as_of:
                refilled += qty
                lateness = max(0.0, rng.normal(3.0 - 2.0 * reliability, 2.0))
                t += pd.Timedelta(days=30.0 + lateness)
            med_rows.append({
                "patient_id": pid, "medicine_id": mid, "doses_per_day": per_day,
                "current_stock": float(max(0, initial_stock + refilled - taken_count)),
                "refill_threshold": float(7 * per_day),
            })

        rate = window_bad / window_total if window_total else 0.0
        labels.append({"patient_id": pid, "non_adherent": int(rate > 0.25)})

    logs = pd.DataFrame(log_rows, columns=LOG_COLUMNS)
    medicines = pd.DataFrame(med_rows, columns=MEDICINE_COLUMNS)
    return logs, medicines, pd.DataFrame(labels), as_of
