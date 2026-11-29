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
