"""Tests for Prometheus /metrics telemetry and weight-hash hardening."""

import hashlib
import re
from datetime import datetime, timedelta, timezone
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

from adherence import edge_model
from adherence.api import create_app

ROOT = Path(__file__).resolve().parents[1]
TOKEN = "unit-test-service-token-0123456789"
AUTH = {"Authorization": f"Bearer {TOKEN}"}


@pytest.fixture()
def client():
    model = edge_model.load(ROOT / "models" / "adherence_weights.json")
    with TestClient(create_app(model, TOKEN)) as c:
        yield c


def _score_payload():
    as_of = datetime(2026, 10, 11)
    schedules = []
    for i in range(14):
        sched = datetime(2026, 10, 10, 8) - timedelta(days=i)
        schedules.append({
            "entryId": f"e{i}",
            "medicineId": "M1",
            "scheduledDateTime": sched.isoformat(),
            "status": "TAKEN_ON_TIME",
            "takenAt": sched.isoformat(),
        })
    return {
        "userId": "user-001",
        "asOf": as_of.isoformat(),
        "schedules": schedules,
        "medicines": [{"medicineId": "M1", "timesPerDay": 1, "currentStock": 30}],
    }


def _prn_forecast_payload():
    as_of = datetime(2026, 10, 30, tzinfo=timezone.utc)
    doses = [
        {
            "day": (as_of - timedelta(days=i)).isoformat(),
            "status": "SKIPPED" if i % 10 < 7 else "TAKEN_ON_TIME",
            "amount": float((i % 3) + 1) if i % 10 >= 7 else 1.0,
        }
        for i in range(30)
    ]
    return {
        "medicineId": "opaque-prn",
        "currentStock": 12.0,
        "lead_time_days": 2.0,
        "asOf": as_of.isoformat(),
        "doses": doses,
    }


def _cold_start_forecast_payload():
    return {
        "medicineId": "opaque-cold",
        "currentStock": 0.0,
        "lead_time_days": 2.0,
        "asOf": "2026-10-30T00:00:00Z",
        "doses": [],
    }


# ---------------------------------------------------------------- positive

def test_metrics_exposes_model_hashes_and_counters(client):
    r = client.get("/metrics", headers=AUTH)
    assert r.status_code == 200
    assert r.headers["content-type"].startswith("text/plain")
    body = r.text
    risk_sha = hashlib.sha256(
        (ROOT / "models" / "adherence_weights.json").read_bytes()
    ).hexdigest()
    forecast_sha = hashlib.sha256(
        (ROOT / "models" / "stock_forecast_weights.json").read_bytes()
    ).hexdigest()
    assert f'adherence_model_info{{model="adherence_risk",sha256="{risk_sha}"}} 1' in body
    assert f'adherence_model_info{{model="stock_forecast",sha256="{forecast_sha}"}} 1' in body
    assert "adherence_stock_forecast_cold_start_total 0" in body
    assert "adherence_stock_forecast_urgency_total" in body
    assert "adherence_stock_forecast_regime_total" in body


def test_metrics_tracks_score_and_forecast_dimensions(client):
    assert client.post(
        "/api/v1/adherence/score", json=_score_payload(), headers=AUTH
    ).status_code == 200
    assert client.post(
        "/api/v1/adherence/stock-forecast", json=_prn_forecast_payload(), headers=AUTH
    ).status_code == 200
    assert client.post(
        "/api/v1/adherence/stock-forecast", json=_cold_start_forecast_payload(), headers=AUTH
    ).status_code == 200

    body = client.get("/metrics", headers=AUTH).text
    assert (
        'adherence_requests_total{endpoint="/api/v1/adherence/score",status_code="200"} 1'
        in body
    )
    assert (
        'adherence_requests_total{endpoint="/api/v1/adherence/stock-forecast",status_code="200"} 2'
        in body
    )
    assert "adherence_stock_forecast_cold_start_total 1" in body
    assert 'adherence_stock_forecast_regime_total{regime="PRN-heavy"} 1' in body
    assert 'adherence_stock_forecast_regime_total{regime="pooled"} 1' in body
    assert 'adherence_stock_forecast_urgency_total{urgency="CRITICAL"} 1' in body


def test_metrics_latency_histogram_buckets_are_monotonic(client):
    client.post("/api/v1/adherence/score", json=_score_payload(), headers=AUTH)
    body = client.get("/metrics", headers=AUTH).text
    bucket_pattern = re.compile(
        r'adherence_inference_latency_seconds_bucket'
        r'\{endpoint="/api/v1/adherence/score",le="([^"]+)"\} (\d+)'
    )
    matches = bucket_pattern.findall(body)
    assert len(matches) >= 5
    counts = [int(count) for _, count in matches]
    assert counts == sorted(counts)
    assert counts[-1] == 1
    assert 'adherence_inference_latency_seconds_count{endpoint="/api/v1/adherence/score"} 1' in body


# ---------------------------------------------------------------- negative

@pytest.mark.negative
def test_metrics_missing_token_is_rejected(client):
    r = client.get("/metrics")
    assert r.status_code == 401
    assert r.headers["www-authenticate"] == "Bearer"


@pytest.mark.negative
@pytest.mark.parametrize("header", [
    "Bearer wrong-token-wrong-token-1234",
    f"Basic {TOKEN}",
    "Bearer ",
])
def test_metrics_bad_token_is_rejected(client, header):
    assert client.get("/metrics", headers={"Authorization": header}).status_code == 401


@pytest.mark.negative
def test_metrics_post_method_is_rejected(client):
    assert client.post("/metrics", headers=AUTH).status_code == 405


@pytest.mark.negative
def test_metrics_counts_422_and_never_leaks_submitted_values(client):
    bad = _score_payload()
    bad["schedules"][0]["doseNotes"] = "SECRET-PATIENT-NOTE"
    assert client.post("/api/v1/adherence/score", json=bad, headers=AUTH).status_code == 422
    bad_forecast = _cold_start_forecast_payload()
    bad_forecast["cohort"] = "SECRET-COHORT-LABEL"
    assert client.post(
        "/api/v1/adherence/stock-forecast", json=bad_forecast, headers=AUTH
    ).status_code == 422

    body = client.get("/metrics", headers=AUTH).text
    assert (
        'adherence_requests_total{endpoint="/api/v1/adherence/score",status_code="422"} 1'
        in body
    )
    assert (
        'adherence_requests_total{endpoint="/api/v1/adherence/stock-forecast",status_code="422"} 1'
        in body
    )
    assert "SECRET-PATIENT-NOTE" not in body
    assert "SECRET-COHORT-LABEL" not in body


@pytest.mark.negative
def test_startup_rejects_tampered_stock_forecast_weights(tmp_path, monkeypatch):
    bad = tmp_path / "stock_forecast_weights.json"
    bad.write_text("{}")
    Path(str(bad) + ".sha256").write_text("0" * 64)
    monkeypatch.setenv("STOCK_FORECAST_WEIGHTS_PATH", str(bad))
    model = edge_model.load(ROOT / "models" / "adherence_weights.json")
    with pytest.raises(ValueError, match="SHA-256"):
        with TestClient(create_app(model, TOKEN)):
            pass


@pytest.mark.negative
def test_startup_rejects_mismatched_stock_forecast_sha256(monkeypatch):
    monkeypatch.setenv("STOCK_FORECAST_WEIGHTS_SHA256", "f" * 64)
    model = edge_model.load(ROOT / "models" / "adherence_weights.json")
    with pytest.raises(ValueError, match="pinned"):
        with TestClient(create_app(model, TOKEN)):
            pass
