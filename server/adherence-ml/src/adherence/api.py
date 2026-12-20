"""FastAPI scoring service (internal, service-to-service).

POST /api/v1/adherence/score takes a user's recent schedule entries and medicine
stock levels (a privacy-minimised subset of the OpenAPI ScheduleEntry and
Medicine schemas) and returns a calibrated non-adherence probability, a risk
tier, an adaptive snooze recommendation and, for High risk, a caregiver alert.

Security:
- Every scoring request needs ``Authorization: Bearer <ADHERENCE_SERVICE_TOKEN>``.
  The service refuses to start without a token (fail closed).
- The model is loaded from integrity-checked JSON weights, never from a pickle.
- Medicine names, dose notes and skip reasons are not accepted (unknown fields
  are rejected) and validation errors never echo the submitted data.
"""

from __future__ import annotations

import hmac
import os
import time
from contextlib import asynccontextmanager
from datetime import datetime
from pathlib import Path
from typing import Annotated, Any, AsyncIterator, Literal

from fastapi import Depends, FastAPI, Header, HTTPException, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from pydantic import BaseModel, ConfigDict, Field

from . import edge_model
from .edge_model import EdgeModel
from .fast_features import single_patient_features
from .tiers import build_alert_plan
from .schema import StockForecastRequest, StockForecastResponse
from .forecast import forecast as stock_forecast

ROOT = Path(__file__).resolve().parents[2]
DEFAULT_WEIGHTS_PATH = ROOT / "models" / "adherence_weights.json"
MIN_TOKEN_LENGTH = 16

Status = Literal["PENDING", "TAKEN_ON_TIME", "TAKEN_LATE", "MISSED", "SKIPPED"]
SnoozeMinutes = Literal[5, 10, 15, 20, 30]


class Strict(BaseModel):
    model_config = ConfigDict(extra="forbid")


class ScheduleInput(Strict):
    """Subset of ScheduleEntry. No doseNotes, skipReason or dosage on purpose."""

    entryId: str | None = Field(default=None, max_length=128)
    medicineId: str = Field(min_length=1, max_length=64)
    scheduledDateTime: datetime
    status: Status
    takenAt: datetime | None = None


class MedicineInput(Strict):
    """Subset of Medicine. No medicationName on purpose."""

    medicineId: str = Field(min_length=1, max_length=64)
    timesPerDay: int = Field(ge=1, le=24)
    currentStock: float | None = Field(default=None, ge=0, le=100000)
    refillThreshold: float | None = Field(default=None, ge=0, le=100000)


class ScoreRequest(Strict):
    userId: str = Field(pattern=r"^[A-Za-z0-9_.-]{1,64}$")
    # Required: the server cannot know the client's timezone, so it never guesses.
    asOf: datetime
    currentSnoozeMin: SnoozeMinutes = 15
    schedules: list[ScheduleInput] = Field(default_factory=list, max_length=5000)
    medicines: list[MedicineInput] = Field(default_factory=list, max_length=50)


class CaregiverAlert(Strict):
    userId: str
    riskProbability: float
    riskTier: str
    priority: str
    message: str
    reasons: list[str]


class ScoreResponse(Strict):
    userId: str
    riskProbability: float = Field(ge=0, le=1)
    riskTier: Literal["Low", "Moderate", "High"]
    recommendedSnoozeMin: SnoozeMinutes
    caregiverAlert: CaregiverAlert | None
    pushScheduleOffsetsMin: list[int]
    hasHistory: bool
    warnings: list[str]
    features: dict[str, float]
    modelVersion: str
    latencyMs: float


def score_request(model: EdgeModel, req: ScoreRequest) -> ScoreResponse:
    started = time.perf_counter()
    features = single_patient_features(
        [{"medicine_id": s.medicineId, "scheduled_at": s.scheduledDateTime,
          "status": s.status, "taken_at": s.takenAt} for s in req.schedules],
        [{"medicine_id": m.medicineId, "doses_per_day": m.timesPerDay,
          "current_stock": m.currentStock, "refill_threshold": m.refillThreshold}
         for m in req.medicines],
        req.asOf,
    )
    has_history = bool(features["has_history"])
    probability = model.probability([features[c] for c in model.feature_columns])
    plan = build_alert_plan(req.userId, probability, req.currentSnoozeMin,
                            features, has_history)
    warnings = [] if has_history else [
        "No usable dose history; the score is not reliable and no caregiver "
        "alert is raised."]
    return ScoreResponse(
        userId=req.userId,
        riskProbability=round(probability, 6),
        riskTier=plan.tier,  # type: ignore[arg-type]
        recommendedSnoozeMin=plan.recommended_snooze_min,  # type: ignore[arg-type]
        caregiverAlert=(CaregiverAlert(**plan.caregiver_alert)
                        if plan.caregiver_alert else None),
        pushScheduleOffsetsMin=plan.push_schedule_offsets_min,
        hasHistory=has_history,
        warnings=warnings,
        features=features,
        modelVersion=model.version,
        latencyMs=round((time.perf_counter() - started) * 1000, 3),
    )


def _unauthorized() -> HTTPException:
    return HTTPException(status_code=401, detail="Missing or invalid service token",
                         headers={"WWW-Authenticate": "Bearer"})


def create_app(model: EdgeModel | None = None,
               service_token: str | None = None) -> FastAPI:
    @asynccontextmanager
    async def lifespan(app: FastAPI) -> AsyncIterator[None]:
        token = service_token or os.environ.get("ADHERENCE_SERVICE_TOKEN", "")
        if len(token) < MIN_TOKEN_LENGTH:
            raise RuntimeError(
                f"ADHERENCE_SERVICE_TOKEN must be set (at least {MIN_TOKEN_LENGTH} "
                "characters); refusing to start without authentication")
        app.state.token = token
        app.state.model = model or edge_model.load(
            Path(os.environ.get("ADHERENCE_WEIGHTS_PATH", str(DEFAULT_WEIGHTS_PATH))),
            os.environ.get("ADHERENCE_WEIGHTS_SHA256") or None)
        yield

    # Internal service: no interactive docs. The contract is api/openapi.yaml.
    app = FastAPI(title="Dosezy Adherence Risk Engine", version="0.2.0",
                  lifespan=lifespan, docs_url=None, redoc_url=None, openapi_url=None)

    @app.exception_handler(HTTPException)
    async def http_error(_: Request, exc: HTTPException) -> JSONResponse:
        code = {401: "UNAUTHORIZED", 404: "NOT_FOUND", 405: "METHOD_NOT_ALLOWED"}.get(
            exc.status_code, "ERROR")
        return JSONResponse({"error": code, "message": str(exc.detail)},
                            status_code=exc.status_code,
                            headers=getattr(exc, "headers", None))

    @app.exception_handler(RequestValidationError)
    async def validation_error(_: Request, exc: RequestValidationError) -> JSONResponse:
        # Report where and why, but never echo the submitted values back.
        details = [{"loc": [str(p) for p in e["loc"]], "message": e["msg"]}
                   for e in exc.errors()]
        return JSONResponse({"error": "VALIDATION_ERROR",
                             "message": "Invalid request body", "details": details},
                            status_code=422)

    @app.get("/health")
    def health() -> dict[str, Any]:
        return {"status": "ok"}

    def require_token(request: Request,
                      authorization: Annotated[str | None, Header()] = None) -> None:
        scheme, _, provided = (authorization or "").partition(" ")
        if scheme.lower() != "bearer" or not hmac.compare_digest(
                provided.strip().encode(), request.app.state.token.encode()):
            raise _unauthorized()

    # The token dependency runs before the body is validated, so callers
    # without a valid token learn nothing about the schema.
    @app.post("/api/v1/adherence/score", response_model=ScoreResponse,
              dependencies=[Depends(require_token)])
    def score(req: ScoreRequest) -> ScoreResponse:
        return score_request(app.state.model, req)

    @app.post("/api/v1/adherence/stock-forecast", response_model=StockForecastResponse,
              dependencies=[Depends(require_token)])
    def forecast_stock(req: StockForecastRequest) -> StockForecastResponse:
        return stock_forecast(req)

    return app


app = create_app()
