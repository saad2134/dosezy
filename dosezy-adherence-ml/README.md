# dosezy-adherence-ml

Internal adherence risk scoring service for Dosezy (Python 3.11). It predicts the
chance of missed doses from schedule entries and medicine stock, and returns a
risk tier, an adaptive snooze length and, for High risk, a caregiver alert.

The contract is `POST /api/v1/adherence/score` in `api/openapi.yaml`. It is an
internal service-to-service endpoint: the patient app never calls it.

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
