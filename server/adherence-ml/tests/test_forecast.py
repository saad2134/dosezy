"""Forecast behavior and input rejection tests."""
from datetime import datetime, timedelta, timezone
from pathlib import Path
import re

import numpy as np
import pytest
from pydantic import ValidationError

from adherence.forecast import forecast, load_weights
from adherence.schema import DoseObservation, StockForecastRequest
from adherence.train_forecast import COHORTS, _calibrate, _cohort_rows


def request(**changes):
    values = {"medicineId": "opaque-1", "currentStock": 14.0,
              "lead_time_days": 2.0,
              "asOf": datetime(2026, 10, 30, tzinfo=timezone.utc),
              "planned_daily_amount": 1.0}
    values.update(changes)
    return StockForecastRequest(**values)


@pytest.mark.negative
def test_negative_stock_is_rejected():
    with pytest.raises(ValidationError):
        request(currentStock=-1)


@pytest.mark.negative
def test_invalid_lead_time_is_rejected():
    with pytest.raises(ValidationError):
        request(lead_time_days=-1)


@pytest.mark.negative
def test_future_observation_is_rejected():
    req = request(doses=[DoseObservation(
        day=datetime(2026, 11, 1, tzinfo=timezone.utc),
        status="TAKEN_ON_TIME", amount=1)])
    with pytest.raises(ValueError, match="after asOf"):
        forecast(req, {"low": 1, "high": 1, "cold_start": 1})


def test_fractional_taken_doses_and_skip_days_inform_velocity():
    as_of = datetime(2026, 10, 30, tzinfo=timezone.utc)
    doses = [DoseObservation(
        day=as_of - timedelta(days=i),
        status="TAKEN_LATE" if i % 3 else "SKIPPED", amount=.5)
        for i in range(14)]
    out = forecast(request(doses=doses), {"low": 1, "high": 1, "cold_start": 1})
    assert out.has_history and out.p10 <= out.p50 <= out.p90


def test_zero_stock_returns_zero_window():
    out = forecast(request(currentStock=0), {"low": 1, "high": 1, "cold_start": 1})
    assert (out.p10, out.p50, out.p90) == (0, 0, 0)
    assert out.urgency == "CRITICAL"


@pytest.mark.negative
def test_weight_hash_tampering_is_rejected(tmp_path: Path):
    weights = tmp_path / "weights.json"
    weights.write_text('{"low":1,"high":1,"cold_start":1}')
    Path(str(weights) + ".sha256").write_text("0" * 64)
    with pytest.raises(ValueError, match="SHA-256"):
        load_weights(weights)


@pytest.mark.parametrize("cohort", COHORTS)
def test_cohort_calibration_coverage_is_near_80_percent(cohort: str):
    # Tolerance is ±0.20 because each held-out synthetic cohort has 75 rows.
    rows = _cohort_rows(np.random.default_rng(17), cohort, 250)
    params = _calibrate(rows)
    test = rows[175:]
    center = test[:, 0] * params["center"]
    observed = np.mean((test[:, 1] >= center * (1 - params["low"])) &
                       (test[:, 1] <= center * (1 + params["high"])))
    assert abs(float(observed) - 0.80) <= 0.20


def test_forecast_source_and_weights_never_use_pickle():
    root = Path(__file__).resolve().parents[1]
    excluded_parts = {".venv", "site-packages", ".mypy_cache", ".pytest_cache"}
    artifact_dirs = [root / name for name in ("models", "src", "edge")
                     if (root / name).is_dir()]
    artifacts = (path for directory in artifact_dirs for path in directory.rglob("*")
                 if not excluded_parts.intersection(path.parts))
    assert not [path for path in artifacts
                if path.is_file() and path.suffix.lower() in {".pkl", ".joblib"}]

    forbidden = re.compile(
        r"(?m)^\s*(?:import\s+(?:pickle|joblib)\b|"
        r"from\s+(?:pickle|joblib)\b)|\b(?:pickle|joblib)\.load\s*\("
    )
    for source in (root / "src/adherence/forecast.py",
                   root / "src/adherence/train_forecast.py"):
        assert not forbidden.search(source.read_text(encoding="utf-8")), source
