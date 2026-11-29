"""Column contracts that mirror the Dosezy Android app's Room entities.

ScheduleEntry  -> LOG_COLUMNS      (scheduledDateTime, status, takenAt)
Medicine       -> MEDICINE_COLUMNS (timesPerDay, currentStock)
"""

from __future__ import annotations

LOG_COLUMNS = ["patient_id", "medicine_id", "scheduled_at", "status", "taken_at"]
MEDICINE_COLUMNS = ["patient_id", "medicine_id", "doses_per_day", "initial_stock"]
REFILL_COLUMNS = ["patient_id", "medicine_id", "refill_at", "quantity"]

# Mirrors MedicationStatus in Schedule.kt
TAKEN_STATUSES = frozenset({"TAKEN_ON_TIME", "TAKEN_LATE"})
NON_ADHERENT_STATUSES = frozenset({"MISSED", "SKIPPED"})
VALID_STATUSES = TAKEN_STATUSES | NON_ADHERENT_STATUSES | {"PENDING"}
