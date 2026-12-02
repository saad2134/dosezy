"""Tests for the Task 5.4 FastAPI scoring service."""

import time
from datetime import datetime, timedelta

import numpy as np
import pytest
from fastapi.testclient import TestClient

from adherence.api import ScoreRequest, create_app, score_request
from adherence.model_store import train_model
from adherence.simulate import CohortConfig

URL = "/api/v1/adherence/score"
AS_OF = datetime(2026, 10, 11)


@pytest.fixture(scope="module")
def bundle():
    return train_model(CohortConfig(n_patients=150, history_days=30, label_days=7,
                                    seed=3))


@pytest.fixture(scope="module")
def client(bundle):
    with TestClient(create_app(bundle)) as c:
        yield c


def payload(status="TAKEN_ON_TIME", days=20, **overrides):
    events = []
    for i in range(days):
        for hour in (8, 20):
            sched = datetime(2026, 10, 10, hour) - timedelta(days=i)
            events.append({
                "medicine_id": "M1", "scheduled_at": sched.isoformat(),
                "status": status,
                "taken_at": sched.isoformat() if status.startswith("TAKEN") else None,
            })
    body = {
        "patient_id": "P-001", "as_of": AS_OF.isoformat(), "events": events,
        "medicines": [{"medicine_id": "M1", "doses_per_day": 2, "initial_stock": 100}],
        "refills": [],
    }
    body.update(overrides)
    return body


# ---------------------------------------------------------------- positive

def test_health_endpoint(client):
    r = client.get("/health")
    assert r.status_code == 200 and r.json()["status"] == "ok"


def test_adherent_patient_is_low_risk(client):
    r = client.post(URL, json=payload("TAKEN_ON_TIME"))
    assert r.status_code == 200
    body = r.json()
    assert body["risk_tier"] == "Low"
    assert body["caregiver_alert"] is None
    assert body["recommended_snooze_min"] == 15
    assert body["has_history"] is True
    assert 0.0 <= body["risk_probability"] <= 1.0


def test_non_adherent_patient_escalates(client):
    r = client.post(URL, json=payload("MISSED"))
    assert r.status_code == 200
    body = r.json()
    assert body["risk_tier"] == "High"
    assert body["recommended_snooze_min"] == 5
    assert body["caregiver_alert"]["priority"] == "high"
    assert body["push_schedule_offsets_min"] == [5, 15, 30]


def test_response_contract_fields(client):
    body = client.post(URL, json=payload()).json()
    assert set(body) == {
        "patient_id", "risk_probability", "risk_tier", "recommended_snooze_min",
        "caregiver_alert", "push_schedule_offsets_min", "has_history", "warnings",
        "features", "model_version", "latency_ms"}


def test_scoring_latency_is_under_20ms(bundle):
    req = ScoreRequest(**payload())
    for _ in range(10):
        score_request(bundle, req)
    times = []
    for _ in range(100):
        start = time.perf_counter()
        score_request(bundle, req)
        times.append((time.perf_counter() - start) * 1000)
    assert np.percentile(times, 95) < 20.0


# ---------------------------------------------------------------- negative

@pytest.mark.negative
def test_missing_as_of_is_rejected(client):
    body = payload()
    del body["as_of"]
    assert client.post(URL, json=body).status_code == 422


@pytest.mark.negative
def test_missing_patient_id_is_rejected(client):
    body = payload()
    del body["patient_id"]
    assert client.post(URL, json=body).status_code == 422


@pytest.mark.negative
@pytest.mark.parametrize("pid", ["", "has space", "a/b", "x" * 65])
def test_invalid_patient_id_is_rejected(client, pid):
    assert client.post(URL, json=payload(patient_id=pid)).status_code == 422


@pytest.mark.negative
def test_invalid_status_is_rejected(client):
    body = payload()
    body["events"][0]["status"] = "TAKEN"
    assert client.post(URL, json=body).status_code == 422


@pytest.mark.negative
def test_unknown_field_is_rejected(client):
    assert client.post(URL, json=payload(extra="x")).status_code == 422


@pytest.mark.negative
def test_malformed_datetime_is_rejected(client):
    body = payload()
    body["events"][0]["scheduled_at"] = "yesterday-ish"
    assert client.post(URL, json=body).status_code == 422


@pytest.mark.negative
def test_too_many_events_are_rejected(client):
    body = payload(days=1)
    body["events"] = body["events"][:1] * 5001
    assert client.post(URL, json=body).status_code == 422


@pytest.mark.negative
def test_unsupported_snooze_is_rejected(client):
    assert client.post(URL, json=payload(current_snooze_min=7)).status_code == 422


@pytest.mark.negative
def test_negative_stock_is_rejected(client):
    meds = [{"medicine_id": "M1", "doses_per_day": 2, "initial_stock": -1}]
    assert client.post(URL, json=payload(medicines=meds)).status_code == 422


@pytest.mark.negative
def test_zero_dose_frequency_is_rejected(client):
    meds = [{"medicine_id": "M1", "doses_per_day": 0, "initial_stock": 5}]
    assert client.post(URL, json=payload(medicines=meds)).status_code == 422


@pytest.mark.negative
def test_zero_refill_quantity_is_rejected(client):
    refills = [{"medicine_id": "M1", "refill_at": "2026-09-01T00:00:00", "quantity": 0}]
    assert client.post(URL, json=payload(refills=refills)).status_code == 422


@pytest.mark.negative
def test_malformed_json_is_rejected(client):
    r = client.post(URL, content="{not json",
                    headers={"Content-Type": "application/json"})
    assert r.status_code == 422


@pytest.mark.negative
def test_wrong_body_type_is_rejected(client):
    assert client.post(URL, json=[1, 2, 3]).status_code == 422


@pytest.mark.negative
def test_null_events_are_rejected(client):
    assert client.post(URL, json=payload(events=None)).status_code == 422


@pytest.mark.negative
def test_missing_logs_return_unreliable_score_without_escalation(client):
    r = client.post(URL, json=payload(events=[]))
    assert r.status_code == 200
    body = r.json()
    assert body["has_history"] is False
    assert body["caregiver_alert"] is None
    assert body["warnings"]


@pytest.mark.negative
def test_only_future_events_count_as_no_history(client):
    body = payload("MISSED")
    for e in body["events"]:
        e["scheduled_at"] = (AS_OF + timedelta(days=3)).isoformat()
    r = client.post(URL, json=body)
    assert r.status_code == 200 and r.json()["has_history"] is False


@pytest.mark.negative
def test_mixed_timezone_offsets_are_accepted(client):
    body = payload()
    body["events"][0]["scheduled_at"] = "2026-10-10T08:00:00+05:30"
    body["events"][1]["scheduled_at"] = "2026-10-10T20:00:00+00:00"
    body["events"][0]["taken_at"] = None
    assert client.post(URL, json=body).status_code == 200


@pytest.mark.negative
def test_timezone_aware_as_of_is_accepted(client):
    body = payload(as_of="2026-10-11T00:00:00+05:30")
    assert client.post(URL, json=body).status_code == 200


@pytest.mark.negative
def test_wrong_http_method_is_rejected(client):
    assert client.get(URL).status_code == 405


@pytest.mark.negative
def test_unknown_route_returns_404(client):
    assert client.post("/api/v1/adherence/other", json={}).status_code == 404
