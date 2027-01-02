# ADR 0005: Weeks 8-9 regime-aware conformal intervals, hardening, and telemetry

## Status
Accepted

## Context
Week 7 delivered probabilistic stock depletion forecasting (`/api/v1/adherence/stock-forecast`),
an opt-in Node hook (`adherenceStockForecastService.ts`), and `QuickRefillAlert.tsx`, but:
- Pooled single-quantile calibration under-covered volatile `PRN-heavy` histories (`0.453` vs
  target `~0.80`).
- `adherenceStockForecastService` and `QuickRefillAlert.tsx` were not wired into live `server/`
  routes or `caregiver/web/` views.
- `server/adherence-ml/Dockerfile` did not copy `stock_forecast_weights.json` or its `.sha256`
  sidecar, and `docker-compose.yml` did not pass `ADHERENCE_STOCK_FORECAST_ENABLED`.
- There was no Prometheus `/metrics` endpoint or reproducible smoke/load probe.

## Decisions

### 1. Regime-aware Mondrian split-conformal intervals (Week 8)
- `forecast.classify_regime(daily_totals)` routes each observed 30-day window into `regular`,
  `high-skip`, `fractional-dose`, or `PRN-heavy` using only observed skip frequency (`zero_ratio`)
  and positive-dose coefficient of variation (`cv_pos`).
- Client-supplied cohort labels are rejected with HTTP 422 (`extra="forbid"`).
- `train_forecast.py` calibrates each regime on router-assigned calibration rows (Mondrian split
  conformal) and keeps a pooled fallback for cold-start or ambiguous windows (`COLD_START_SPREAD = 1.5`).
- Held-out coverage through `load_weights()`/`forecast()`: `regular=1.000`, `high-skip=0.787`,
  `fractional-dose=0.840`, `PRN-heavy=0.867`, `overall=0.873` (`pinball_p10=0.926`,
  `pinball_p50=2.525`, `pinball_p90=1.235`).

### 2. End-to-end opt-in wiring (`server/` -> `caregiver/web/`, Week 8)
- `StockForecastCoordinator` wraps `AdherenceStockForecastService` behind
  `ADHERENCE_STOCK_FORECAST_ENABLED` (default `false`), selects only allow-listed DB columns
  (never names, notes, instructions, or `doseNotes`), debounces per medicine, caches latest
  results, and pushes `stock_forecast` SSE events only to `CONFIRMED` caregivers with `FULL` or
  `ADHERENCE` sharing scope.
- `GET /v1/caregiver/patients/:patientId/stock-forecasts` hydrates the caregiver dashboard on load.
- `QuickRefillAlert.tsx` is mounted alongside `MedicalAlerts.tsx` in `DashboardPage.tsx` with
  loading, error, empty, and cold-start states.
- `patient/android` remains untouched and 100% offline-first.

### 3. Container hardening and pinned weights (Week 9)
- `server/adherence-ml/Dockerfile` now copies both `adherence_weights.json(.sha256)` and
  `stock_forecast_weights.json(.sha256)`, runs as non-root `USER app` (uid `10001`), ships only
  `requirements-serve.txt` (no pandas/numpy/scikit-learn), and defines an explicit `/health`
  `HEALTHCHECK`.
- `api.py` loads and verifies `stock_forecast_weights.json` once at startup (honoring optional
  `STOCK_FORECAST_WEIGHTS_PATH` and `STOCK_FORECAST_WEIGHTS_SHA256`), failing closed on tampering
  or hash mismatch.
- `docker-compose.yml` passes `ADHERENCE_STOCK_FORECAST_ENABLED` and
  `STOCK_FORECAST_WEIGHTS_SHA256` via `${...}` substitution (no hardcoded secrets) and adds a
  `/health` healthcheck to `dosezy-server`. `dosezy-adherence-ml` remains internal-only (`expose`,
  no `ports`, `internal: true` network, `read_only: true`, `cap_drop: [ALL]`,
  `no-new-privileges:true`).

### 4. Stdlib Prometheus `/metrics` (Week 9)
- `src/adherence/metrics.py` exposes `GET /metrics` in Prometheus 0.0.4 text format with zero new
  runtime dependencies:
  - `adherence_model_info{model,sha256}` (real SHA-256 digests for both weight files)
  - `adherence_requests_total{endpoint,status_code}`
  - `adherence_inference_latency_seconds` histogram
  - `adherence_stock_forecast_cold_start_total`
  - `adherence_stock_forecast_urgency_total{urgency}`
  - `adherence_stock_forecast_regime_total{regime}`
- `/metrics` requires `Authorization: Bearer <ADHERENCE_SERVICE_TOKEN>` (consistent with ADR 0004
  fail-closed auth) and never records patient identifiers or submitted payload values.

### 5. Reproducible smoke/load probe (`scripts/smoke_load.py`)
- Pure stdlib probe verifying `/health`, `401` guards on `/score` and `/metrics`, `422` guard on
  untrusted `cohort` field, p50/p95/p99/max latencies across configurable request bursts, and
  presence of all Prometheus metric families.
- Measured **loopback HTTP** run (`n=200` per endpoint, fresh TCP connection per request via
  `urllib` against local `uvicorn` on Windows):
  - `/api/v1/adherence/score`: `p50=2.96ms`, `p95=26.39ms`, `p99=27.30ms`, `max=29.04ms`
  - `/api/v1/adherence/stock-forecast`: `p50=3.62ms`, `p95=24.90ms`, `p99=28.02ms`, `max=29.04ms`
- Note: `/score` p95 (`26.39ms`) and `/stock-forecast` p95 (`24.90ms`) are **above** the `20ms`
  target used for the pure in-process function-level benchmark (`test_scoring_latency_is_under_20ms`).
  They differ because `smoke_load.py` measures end-to-end loopback HTTP with a new TCP connection,
  FastAPI routing, Bearer auth, JSON serialization, and Pydantic validation on every request (whereas
  the function-level benchmark calls `score_request()` directly in memory).
- Docker Compose container smoke results (`docker compose ps`, non-root `uid`, in-container
  `/health`, unpublished port `8000`, `docker stats` memory): **pending (to be filled from
  `docs/evidence/docker-smoke.txt`)**.

## How to Record the 90-Second Demo
Demo link: **pending (to be filled from `docs/evidence/docker-smoke.txt` and recorded walkthrough)**.

Checklist:
1. Start the opt-in stack: set `ADHERENCE_SERVICE_TOKEN` (>= 16 chars), `ADHERENCE_ML_URL=http://dosezy-adherence-ml:8000`, and `ADHERENCE_STOCK_FORECAST_ENABLED=true`, then run `docker compose --profile adherence up -d --build`.
2. Show the `/health` check passing (`docker inspect --format '{{.State.Health.Status}}' dosezy-adherence-ml` and in-container `urllib` probe).
3. Run one authenticated `/api/v1/adherence/stock-forecast` call (and show `GET /metrics` with Bearer token).
4. Open the caregiver web dashboard and show `QuickRefillAlert` rendered alongside `MedicalAlerts`.
5. Jointly with Track B (@YAKSHITH684), show `docker compose --profile rag up` -> multilingual `/query` -> RAG `/metrics`.

## Limitations
- Synthetic cohorts are still used for stock-forecast calibration and adherence training (ADR 0001).
- Internal HTTP on `adherence-internal` has no TLS/mTLS and uses a single shared bearer token.
- Track B (`server/rag-engine/`, `website/`) hardening and benchmarks are owned separately by
  @YAKSHITH684.
