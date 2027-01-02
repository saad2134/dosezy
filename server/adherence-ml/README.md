# dosezy-adherence-ml

Internal adherence risk scoring service for Dosezy (Python 3.11). It predicts the
chance of missed doses from schedule entries and medicine stock, and returns a
risk tier, an adaptive snooze length and, for High risk, a caregiver alert.

The contract is `POST /api/v1/adherence/score` in `api/openapi.yaml`. It is an
internal service-to-service endpoint: the patient app never calls it.

## Probabilistic stock forecast

`adherence.forecast` estimates observed daily use from taken dose amounts.
Skipped and missed days contribute zero use, so gaps and streaks reduce the
estimated velocity; fractional amounts and PRN bursts retain their observed
magnitude. Short histories and 30-day windows with zero taken doses use the planned daily
amount (when provided) or fall back to the cold-start path with a warning and
wider interval. Returned horizons and `refill_by` offsets are capped at
`MAX_HORIZON_DAYS` (365 days). Quantile bounds are ordered p10 <= p50 <= p90.
Refill timing subtracts pharmacy lead time and the p90-p50 uncertainty margin
from p10. Urgency is CRITICAL when p10 is within lead time, HIGH when p50 is
within lead time + 2 days, MEDIUM within lead time + 7 days, otherwise LOW.

Weights are JSON only and checked against the adjacent `.sha256` file. No
patient records are used for training; the evaluator uses synthetic cohorts.
Requests identify a medicine with an opaque ID and never include names or notes.
The evaluator uses a fixed seed and separate train, calibration, and held-out
test partitions for regular, high-skip, fractional-dose, and PRN-heavy synthetic
cohorts. Split conformal calibration targets an 80% p10-p90 interval using
Mondrian per-regime quantiles routed purely from observed 30-day dose
dispersion and skip frequency (never client cohort labels), with a pooled
fallback quantile for cold-start or ambiguous windows. Run it from this
directory with `$env:PYTHONPATH = "src"; python -m adherence.train_forecast` to
write the calibrated JSON weights and regenerate their SHA-256 file:

```text
regular: interval_coverage=1.000 pinball_p10=0.000 pinball_p50=0.000 pinball_p90=0.000
regular (regime_routed_production): interval_coverage=1.000
high-skip: interval_coverage=0.760 pinball_p10=1.662 pinball_p50=3.695 pinball_p90=1.729
high-skip (regime_routed_production): interval_coverage=0.787
fractional-dose: interval_coverage=0.827 pinball_p10=0.581 pinball_p50=1.080 pinball_p90=0.511
fractional-dose (regime_routed_production): interval_coverage=0.840
PRN-heavy: interval_coverage=0.893 pinball_p10=1.459 pinball_p50=5.326 pinball_p90=2.699
PRN-heavy (regime_routed_production): interval_coverage=0.867
overall (regime_routed_production): interval_coverage=0.873 pinball_p10=0.926 pinball_p50=2.525 pinball_p90=1.235
pooled (fallback): center=1.0000 low=0.1733 high=0.1733
```

## Setup and tests
```
py -3.11 -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -r requirements-dev.txt
pytest -q
```
Java and `kotlinc` on PATH make the Python vs Kotlin parity test run; without
them it is skipped (CI always runs it). `OpenAPI` and `docker-compose` checks run
when this folder sits inside the full Dosezy repository.

## Run the service locally
```
$env:ADHERENCE_SERVICE_TOKEN = "<at least 16 random characters>"
uvicorn adherence.api:app --app-dir src --port 8000
```
Generate a token with `python -c "import secrets; print(secrets.token_urlsafe(32))"`.
Requests need `Authorization: Bearer <token>`. The service refuses to start
without a token or with weights that fail their SHA-256 check. Optional:
`ADHERENCE_WEIGHTS_SHA256` and `STOCK_FORECAST_WEIGHTS_SHA256` pin the expected
hashes of the two JSON weights files.

## Observability & smoke / load check (Week 9)
`GET /metrics` exposes Prometheus 0.0.4 metrics (protected by the same bearer
token; zero extra serving dependencies):
- `adherence_model_info{model,sha256}`
- `adherence_requests_total{endpoint,status_code}`
- `adherence_inference_latency_seconds` histogram
- `adherence_stock_forecast_cold_start_total`
- `adherence_stock_forecast_urgency_total{urgency}`
- `adherence_stock_forecast_regime_total{regime}`

Run the stdlib smoke and latency probe against a running instance:
```
$env:ADHERENCE_SERVICE_TOKEN = "<same token>"
python scripts/smoke_load.py --url http://127.0.0.1:8000 --count 200
```
See [ADR 0005](docs/adr/0005-week8-9-regime-calibration-hardening-and-telemetry.md)
for hardening details and the 90-second capstone demo walkthrough.

## With Docker Compose (opt-in, internal only)
Put these in the repository's `.env`, then start the profile:
```
ADHERENCE_SERVICE_TOKEN=<random token>
ADHERENCE_ML_URL=http://dosezy-adherence-ml:8000
docker compose --profile adherence up -d --build
```
The service has no published port and is only on an internal network.

## Layout
- `src/adherence/`: `api.py` (service), `edge_model.py` (pure-weight scorer and
  integrity checks), `fast_features.py` (serving features), `features.py`
  (pandas reference for training), `simulate.py`, `train.py`, `tiers.py`,
  `export_weights.py`, `benchmark.py`
- `models/`: exported weights, their SHA-256, and the shared parity vectors.
  Treat these as generated: do not edit them, and do not re-export unless the
  model changes (`python -m adherence.export_weights`).
- `edge/kotlin/`: zero-dependency Kotlin scorer and parity check
- `docs/adr/`: decisions; `docs/figures/`: calibration and latency plots

## Evidence commands
```
python -m adherence.train       # model metrics + calibration plot
python -m adherence.benchmark   # latency (function, real HTTP, pandas) + plot
```
(set `$env:PYTHONPATH = "src"` first when running modules with `python -m`)
