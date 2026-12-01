# dosezy-adherence-ml

Adherence risk scoring microservice for Dosezy (Python 3.11).

## Setup
```
py -3.11 -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -r requirements-dev.txt
pytest -q
```

## Layout
- `src/adherence/simulate.py`: synthetic cohorts
- `src/adherence/features.py`: Task 5.1 feature engineering
- `tests/`: positive and `@pytest.mark.negative` tests
- `ci/adherence-ml-ci.yml`: copy to `.github/workflows/adherence-ml-ci.yml`
- `docs/adr/`: architecture decision records

## Run the API
```
uvicorn adherence.api:app --app-dir src --port 8000
```
Docs at http://127.0.0.1:8000/docs. Endpoint: `POST /api/v1/adherence/score`.

## Evidence for the PR
```
python -m adherence.train       # Task 5.2 metrics + calibration plot
python -m adherence.benchmark   # Task 5.4 latency + docs/figures/latency.png
pytest -q                       # full suite
```
