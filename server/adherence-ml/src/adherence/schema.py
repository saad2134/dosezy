"""Column and feature contracts shared by training and serving (no pandas here).

The cloud/OpenAPI models are the source of truth:
  ScheduleEntry -> LOG_COLUMNS      (scheduledDateTime, status, takenAt)
  Medicine      -> MEDICINE_COLUMNS (timesPerDay, currentStock, refillThreshold)
Medicine names, dose notes and skip reasons are never used or accepted.
"""

from __future__ import annotations

from datetime import date, datetime, timezone
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field, model_validator

LOG_COLUMNS = ["patient_id", "medicine_id", "scheduled_at", "status", "taken_at"]
MEDICINE_COLUMNS = ["patient_id", "medicine_id", "doses_per_day", "current_stock",
                    "refill_threshold"]

# Mirrors MedicationStatus in the OpenAPI spec and Schedule.kt
TAKEN_STATUSES = frozenset({"TAKEN_ON_TIME", "TAKEN_LATE"})
NON_ADHERENT_STATUSES = frozenset({"MISSED", "SKIPPED"})
VALID_STATUSES = TAKEN_STATUSES | NON_ADHERENT_STATUSES | {"PENDING"}

FEATURE_COLUMNS = [
    "skip_ratio_7d",
    "skip_ratio_30d",
    "dose_time_std_min",
    "depletion_rate_per_day",
    "days_of_stock_left",
    "stock_risk_flag",
    "weekday_weekend_delta",
    "has_history",
]
MAX_STOCK_DAYS = 365.0
LOW_STOCK_DAYS = 3.0


class ForecastStrict(BaseModel):
    model_config = ConfigDict(extra="forbid")


class DoseObservation(ForecastStrict):
    day: datetime
    status: Literal["TAKEN_ON_TIME", "TAKEN_LATE", "SKIPPED", "MISSED"]
    amount: float = Field(gt=0, le=100)


class StockForecastRequest(ForecastStrict):
    medicineId: str = Field(min_length=1, max_length=64, pattern=r"^[A-Za-z0-9_.-]+$")
    currentStock: float = Field(ge=0, le=100000)
    lead_time_days: float = Field(ge=0, le=365)
    asOf: datetime
    doses: list[DoseObservation] = Field(default_factory=list, max_length=5000)
    planned_daily_amount: float | None = Field(default=None, gt=0, le=100)

    @model_validator(mode="after")
    def normalize_timestamps(self) -> "StockForecastRequest":
        """Treat naive timestamps as UTC and reject observations after asOf."""
        if self.asOf.tzinfo is None or self.asOf.utcoffset() is None:
            self.asOf = self.asOf.replace(tzinfo=timezone.utc)
        else:
            self.asOf = self.asOf.astimezone(timezone.utc)
        for item in self.doses:
            if item.day.tzinfo is None or item.day.utcoffset() is None:
                item.day = item.day.replace(tzinfo=timezone.utc)
            else:
                item.day = item.day.astimezone(timezone.utc)
            if item.day > self.asOf:
                raise ValueError("dose day cannot be after asOf")
        return self


class StockForecastResponse(ForecastStrict):
    medicineId: str
    p10: float
    p50: float
    p90: float
    refill_by: date | None
    urgency: Literal["LOW", "MEDIUM", "HIGH", "CRITICAL"]
    has_history: bool
    warnings: list[str]
