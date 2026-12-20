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
magnitude. Short histories use the planned daily amount (or observed average)
with a wider cold-start band. Quantile bounds are ordered p10 <= p50 <= p90.
Refill timing subtracts pharmacy lead time and the p90-p50 uncertainty margin
from p10. Urgency is CRITICAL when p10 is within lead time, HIGH when p50 is
within lead time + 2 days, MEDIUM within lead time + 7 days, otherwise LOW.

Weights are JSON only and checked against the adjacent `.sha256` file. No
patient records are used for training; the evaluator uses synthetic cohorts.
Requests identify a medicine with an opaque ID and never include names or notes.
The evaluator uses a fixed seed and separate train, calibration, and held-out
test partitions for regular, high-skip, fractional-dose, and PRN-heavy synthetic
cohorts. Split conformal calibration targets an 80% p10-p90 interval. Its output
reports empirical p10-p90 coverage and pinball loss for p10, p50, and p90 for
each held-out cohort; these are computed from that run. Run it from this
directory with `$env:PYTHONPATH = "src"; python -m adherence.train_forecast`
to write the calibrated JSON weights and regenerate their SHA-256 file.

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
`ADHERENCE_WEIGHTS_SHA256` pins the expected hash of the weights file.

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
