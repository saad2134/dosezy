"""Forecast behavior and input rejection tests."""
from datetime import datetime, timedelta, timezone
from pathlib import Path
import re

import numpy as np
import pytest
from pydantic import ValidationError

from adherence.forecast import MAX_HORIZON_DAYS, classify_regime, forecast, load_weights
from adherence.schema import DoseObservation, StockForecastRequest
from adherence.train_forecast import COHORTS, _calibrate, _cohort_rows, _cohort_samples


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
    with pytest.raises(ValidationError, match="after asOf"):
        request(doses=[DoseObservation(
            day=datetime(2026, 11, 1, tzinfo=timezone.utc),
            status="TAKEN_ON_TIME", amount=1)])


@pytest.mark.negative
def test_mixed_naive_and_aware_timestamps_are_compared_as_utc():
    req = request(asOf=datetime(2026, 10, 30), doses=[DoseObservation(
        day=datetime(2026, 10, 29, tzinfo=timezone.utc),
        status="TAKEN_ON_TIME", amount=1)])
    assert req.asOf.tzinfo == timezone.utc
    assert req.doses[0].day.tzinfo == timezone.utc


@pytest.mark.negative
def test_mixed_naive_and_aware_future_dose_raises_validation_error():
    with pytest.raises(ValidationError, match="after asOf"):
        request(asOf=datetime(2026, 10, 30), doses=[DoseObservation(
            day=datetime(2026, 10, 30, 1, tzinfo=timezone.utc),
            status="TAKEN_ON_TIME", amount=1)])


@pytest.mark.negative
def test_naive_timestamps_are_normalized_to_utc():
    req = request(asOf=datetime(2026, 10, 30), doses=[DoseObservation(
        day=datetime(2026, 10, 29), status="TAKEN_ON_TIME", amount=1)])
    assert req.asOf.utcoffset() == timedelta(0)
    assert req.doses[0].day.utcoffset() == timedelta(0)


def test_forecast_with_loaded_weights_has_nontrivial_interval():
    as_of = datetime(2026, 10, 30, tzinfo=timezone.utc)
    # High-skip observed history routes to a volatile regime (non-trivial band).
    doses = [DoseObservation(
        day=as_of - timedelta(days=i),
        status="SKIPPED" if i % 3 == 0 else "TAKEN_ON_TIME", amount=1.0)
        for i in range(15)]
    out = forecast(request(currentStock=30.0, doses=doses), load_weights())
    assert out.has_history is True
    assert out.p10 < out.p50 < out.p90
    assert (out.p90 - out.p10) / out.p50 >= 0.25


def test_regime_routing_classifies_observed_volatility():
    assert classify_regime([1.0] * 30) == "regular"
    assert classify_regime([0.25, 0.5, 0.75, 1.0] * 7 + [0.5, 0.5]) == "fractional-dose"
    assert classify_regime(([0.0] * 4 + [0.55] * 6) * 3) == "high-skip"
    assert classify_regime(([0.0] * 7 + [1.0, 2.0, 3.0]) * 3) == "PRN-heavy"


def test_regime_routed_prn_interval_is_wider_than_regular():
    as_of = datetime(2026, 10, 30, tzinfo=timezone.utc)
    weights = load_weights()
    regular_doses = [DoseObservation(
        day=as_of - timedelta(days=i), status="TAKEN_ON_TIME", amount=1.0)
        for i in range(30)]
    prn_doses = [DoseObservation(
        day=as_of - timedelta(days=i),
        status="SKIPPED" if i % 10 < 7 else "TAKEN_ON_TIME",
        amount=float((i % 3) + 1) if i % 10 >= 7 else 1.0)
        for i in range(30)]
    reg_out = forecast(request(currentStock=30.0, doses=regular_doses), weights)
    prn_out = forecast(request(currentStock=30.0, doses=prn_doses), weights)
    assert reg_out.p10 <= reg_out.p50 <= reg_out.p90
    assert prn_out.p10 < prn_out.p50 < prn_out.p90
    reg_rel = (reg_out.p90 - reg_out.p10) / reg_out.p50
    prn_rel = (prn_out.p90 - prn_out.p10) / prn_out.p50
    assert prn_rel > reg_rel


def test_regime_routed_loaded_weights_cover_at_least_78_percent():
    rng = np.random.default_rng(17)
    weights = load_weights()
    as_of = datetime(2026, 10, 30, tzinfo=timezone.utc)
    all_hits: list[bool] = []
    for cohort in COHORTS:
        _, samples = _cohort_samples(rng, cohort, 250)
        cohort_hits: list[bool] = []
        for idx, (stock, observed, target) in enumerate(samples[175:]):
            doses = [
                DoseObservation(
                    day=as_of - timedelta(days=len(observed) - 1 - day_idx),
                    status="TAKEN_ON_TIME" if amount > 0 else "SKIPPED",
                    amount=amount if amount > 0 else 1.0,
                )
                for day_idx, amount in enumerate(observed)
            ]
            out = forecast(
                StockForecastRequest(
                    medicineId=f"eval-{idx}",
                    currentStock=stock,
                    lead_time_days=2.0,
                    asOf=as_of,
                    doses=doses,
                ),
                weights,
            )
            assert out.p10 <= out.p50 <= out.p90
            cohort_hits.append(out.p10 <= target <= out.p90)
        assert float(np.mean(cohort_hits)) >= 0.78, cohort
        all_hits.extend(cohort_hits)
    assert float(np.mean(all_hits)) >= 0.78


@pytest.mark.negative
def test_untrusted_cohort_field_is_rejected():
    with pytest.raises(ValidationError):
        request(cohort="regular")


@pytest.mark.negative
@pytest.mark.parametrize("planned", [None, 2.0])
def test_all_skipped_history_does_not_overflow(planned):
    as_of = datetime(2026, 10, 30, tzinfo=timezone.utc)
    doses = [DoseObservation(
        day=as_of - timedelta(days=i),
        status="SKIPPED", amount=1.0)
        for i in range(14)]
    req = request(currentStock=1000.0, doses=doses, planned_daily_amount=planned)
    out = forecast(req, load_weights())
    assert out.has_history is False
    assert out.warnings
    assert 0.0 <= out.p10 <= out.p50 <= out.p90 <= MAX_HORIZON_DAYS
    assert out.refill_by is not None
    assert 0 <= (out.refill_by - req.asOf.date()).days <= MAX_HORIZON_DAYS


@pytest.mark.negative
@pytest.mark.parametrize("planned", [None, 2.0])
def test_prn_dry_spell_does_not_overflow(planned):
    as_of = datetime(2026, 10, 30, tzinfo=timezone.utc)
    old_taken = [DoseObservation(
        day=as_of - timedelta(days=40 + i),
        status="TAKEN_ON_TIME", amount=0.5)
        for i in range(5)]
    recent_skipped = [DoseObservation(
        day=as_of - timedelta(days=i),
        status="SKIPPED", amount=1.0)
        for i in range(5)]
    req = request(currentStock=1000.0, doses=old_taken + recent_skipped,
                  planned_daily_amount=planned)
    out = forecast(req, load_weights())
    assert out.has_history is False
    assert out.warnings
    assert 0.0 <= out.p10 <= out.p50 <= out.p90 <= MAX_HORIZON_DAYS
    assert out.refill_by is not None
    assert 0 <= (out.refill_by - req.asOf.date()).days <= MAX_HORIZON_DAYS


@pytest.mark.negative
def test_zero_taken_uses_planned_daily_amount():
    as_of = datetime(2026, 10, 30, tzinfo=timezone.utc)
    doses = [DoseObservation(
        day=as_of - timedelta(days=i),
        status="SKIPPED", amount=1.0)
        for i in range(10)]
    req = request(currentStock=20.0, doses=doses, planned_daily_amount=2.0)
    out = forecast(req, load_weights())
    assert out.has_history is False
    assert out.warnings
    assert out.p50 == 10.0
    assert out.p10 <= out.p50 <= out.p90 <= MAX_HORIZON_DAYS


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
