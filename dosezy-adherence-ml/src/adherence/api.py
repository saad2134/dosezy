"""Task 5.4: FastAPI scoring service.

POST /api/v1/adherence/score takes a patient's dose logs and returns a
calibrated non-adherence probability, a risk tier, an adaptive snooze
recommendation and, for High risk, a caregiver alert payload.
"""

from __future__ import annotations

import time
from contextlib import asynccontextmanager
from datetime import datetime
from typing import Any, AsyncIterator, Literal

from fastapi import FastAPI
from pydantic import BaseModel, ConfigDict, Field

from .fast_features import single_patient_features
from .model_store import ModelBundle, load_or_train, predict_probability
from .tiers import build_alert_plan

Status = Literal["PENDING", "TAKEN_ON_TIME", "TAKEN_LATE", "MISSED", "SKIPPED"]
SnoozeMinutes = Literal[5, 10, 15, 20, 30]


class Strict(BaseModel):
    model_config = ConfigDict(extra="forbid")


class DoseEvent(Strict):
    medicine_id: str = Field(min_length=1, max_length=64)
    scheduled_at: datetime
    status: Status
    taken_at: datetime | None = None


class MedicineInfo(Strict):
    medicine_id: str = Field(min_length=1, max_length=64)
    doses_per_day: int = Field(ge=1, le=24)
    initial_stock: float = Field(ge=0, le=100000)


class RefillEvent(Strict):
    medicine_id: str = Field(min_length=1, max_length=64)
    refill_at: datetime
    quantity: float = Field(gt=0, le=100000)


class ScoreRequest(Strict):
    patient_id: str = Field(pattern=r"^[A-Za-z0-9_.-]{1,64}$")
    # Required: the server cannot know the client's timezone, so it never guesses.
    as_of: datetime
    current_snooze_min: SnoozeMinutes = 15
    events: list[DoseEvent] = Field(default_factory=list, max_length=5000)
    medicines: list[MedicineInfo] = Field(default_factory=list, max_length=50)
    refills: list[RefillEvent] = Field(default_factory=list, max_length=500)


class CaregiverAlert(Strict):
    patient_id: str
    risk_probability: float
    risk_tier: str
    priority: str
    message: str
    reasons: list[str]


class ScoreResponse(Strict):
    patient_id: str
    risk_probability: float = Field(ge=0, le=1)
    risk_tier: Literal["Low", "Moderate", "High"]
    recommended_snooze_min: SnoozeMinutes
    caregiver_alert: CaregiverAlert | None
    push_schedule_offsets_min: list[int]
    has_history: bool
    warnings: list[str]
    features: dict[str, float]
    model_version: str
    latency_ms: float


def score_request(bundle: ModelBundle, req: ScoreRequest) -> ScoreResponse:
    started = time.perf_counter()
    features = single_patient_features(
        [{"medicine_id": e.medicine_id, "scheduled_at": e.scheduled_at,
          "status": e.status, "taken_at": e.taken_at} for e in req.events],
        [m.model_dump() for m in req.medicines],
        [r.model_dump() for r in req.refills],
        req.as_of,
    )
    has_history = bool(features["has_history"])
    probability = predict_probability(
        bundle, [features[c] for c in bundle.feature_columns])
    plan = build_alert_plan(req.patient_id, probability, req.current_snooze_min,
                            features, has_history)
    warnings = [] if has_history else [
        "No usable dose history; the score is not reliable and no caregiver "
        "alert is raised."]
    return ScoreResponse(
        patient_id=req.patient_id,
        risk_probability=round(probability, 6),
        risk_tier=plan.tier,  # type: ignore[arg-type]
        recommended_snooze_min=plan.recommended_snooze_min,  # type: ignore[arg-type]
        caregiver_alert=(CaregiverAlert(**plan.caregiver_alert)
                         if plan.caregiver_alert else None),
        push_schedule_offsets_min=plan.push_schedule_offsets_min,
        has_history=has_history,
        warnings=warnings,
        features=features,
        model_version=bundle.version,
        latency_ms=round((time.perf_counter() - started) * 1000, 3),
    )


def create_app(bundle: ModelBundle | None = None) -> FastAPI:
    @asynccontextmanager
    async def lifespan(app: FastAPI) -> AsyncIterator[None]:
        app.state.bundle = bundle or load_or_train()  # loaded once, not per request
        yield

    app = FastAPI(title="Dosezy Adherence Risk Engine", version="0.1.0",
                  lifespan=lifespan)

    @app.get("/health")
    def health() -> dict[str, Any]:
        return {"status": "ok", "model_version": app.state.bundle.version}

    @app.post("/api/v1/adherence/score", response_model=ScoreResponse)
    def score(req: ScoreRequest) -> ScoreResponse:
        return score_request(app.state.bundle, req)

    return app


app = create_app()
