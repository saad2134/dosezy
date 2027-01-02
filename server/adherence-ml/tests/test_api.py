"""Tests for the FastAPI scoring service (contract, auth, privacy)."""

import time
from datetime import datetime, timedelta
from pathlib import Path

import numpy as np
import pytest
from fastapi.testclient import TestClient

from adherence import edge_model
from adherence.api import ScoreRequest, create_app, score_request

URL = "/api/v1/adherence/score"
FORECAST_URL = "/api/v1/adherence/stock-forecast"
TOKEN = "unit-test-service-token-0123456789"
AS_OF = datetime(2026, 10, 11)
ROOT = Path(__file__).resolve().parents[1]
AUTH = {"Authorization": f"Bearer {TOKEN}"}


@pytest.fixture(scope="module")
def model():
    return edge_model.load(ROOT / "models" / "adherence_weights.json")


@pytest.fixture(scope="module")
def client(model):
    with TestClient(create_app(model, TOKEN)) as c:
        yield c


def payload(status="TAKEN_ON_TIME", days=20, **overrides):
    schedules = []
    for i in range(days):
        for hour in (8, 20):
            sched = datetime(2026, 10, 10, hour) - timedelta(days=i)
            schedules.append({
                "entryId": f"e{i}-{hour}", "medicineId": "M1",
                "scheduledDateTime": sched.isoformat(), "status": status,
                "takenAt": sched.isoformat() if status.startswith("TAKEN") else None,
            })
    body = {"userId": "user-001", "asOf": AS_OF.isoformat(), "schedules": schedules,
            "medicines": [{"medicineId": "M1", "timesPerDay": 2,
                           "currentStock": 100, "refillThreshold": 10}]}
    body.update(overrides)
    return body


def post(client, body, headers=AUTH):
    return client.post(URL, json=body, headers=headers)


# ---------------------------------------------------------------- positive

def test_health_needs_no_auth_and_reveals_nothing_else(client):
    r = client.get("/health")
    assert r.status_code == 200 and r.json() == {"status": "ok"}


def test_adherent_patient_is_low_risk(client):
    r = post(client, payload("TAKEN_ON_TIME"))
    assert r.status_code == 200
    body = r.json()
    assert body["riskTier"] == "Low"
    assert body["caregiverAlert"] is None
    assert body["recommendedSnoozeMin"] == 15
    assert body["hasHistory"] is True


def test_non_adherent_patient_escalates(client):
    body = post(client, payload("MISSED")).json()
    assert body["riskTier"] == "High"
    assert body["recommendedSnoozeMin"] == 5
    assert body["caregiverAlert"]["priority"] == "high"
    assert body["pushScheduleOffsetsMin"] == [5, 15, 30]
    assert len(body["caregiverAlert"]["reasons"]) >= 1


def test_response_contract_fields(client):
    body = post(client, payload()).json()
    assert set(body) == {
        "userId", "riskProbability", "riskTier", "recommendedSnoozeMin",
        "caregiverAlert", "pushScheduleOffsetsMin", "hasHistory", "warnings",
        "features", "modelVersion", "latencyMs"}


def test_alert_never_contains_medicine_identifiers(client):
    alert = post(client, payload("MISSED")).json()["caregiverAlert"]
    assert set(alert) == {"userId", "riskProbability", "riskTier", "priority",
                          "message", "reasons"}
    assert "M1" not in str(alert)


def test_scoring_latency_is_under_20ms(model):
    req = ScoreRequest(**payload())
    for _ in range(10):
        score_request(model, req)
    times = []
    for _ in range(100):
        start = time.perf_counter()
        score_request(model, req)
        times.append((time.perf_counter() - start) * 1000)
    assert np.percentile(times, 95) < 20.0


# ---------------------------------------------------------------- negative

@pytest.mark.negative
def test_missing_token_is_rejected(client):
    r = client.post(URL, json=payload())
    assert r.status_code == 401
    assert r.headers["www-authenticate"] == "Bearer"
    assert r.json()["error"] == "UNAUTHORIZED"


@pytest.mark.negative
@pytest.mark.parametrize("header", [
    "Bearer wrong-token-wrong-token-1234", "Bearer ", "Bearer", TOKEN,
    f"Basic {TOKEN}", f"Bearer {TOKEN}x"])
def test_wrong_or_malformed_token_is_rejected(client, header):
    assert post(client, payload(), {"Authorization": header}).status_code == 401


@pytest.mark.negative
def test_auth_is_checked_before_schema_validation(client):
    # An unauthenticated caller must not learn anything about the schema.
    r = client.post(URL, json={"nonsense": True})
    assert r.status_code == 401 and "details" not in r.json()


@pytest.mark.negative
def test_service_refuses_to_start_without_a_token(model, monkeypatch):
    monkeypatch.delenv("ADHERENCE_SERVICE_TOKEN", raising=False)
    with pytest.raises(RuntimeError, match="ADHERENCE_SERVICE_TOKEN"):
        with TestClient(create_app(model)):
            pass


@pytest.mark.negative
def test_service_refuses_a_short_token(model):
    with pytest.raises(RuntimeError):
        with TestClient(create_app(model, "short")):
            pass


@pytest.mark.negative
def test_service_refuses_to_start_with_tampered_weights(tmp_path, monkeypatch):
    bad = tmp_path / "w.json"
    bad.write_text("{}")
    Path(str(bad) + ".sha256").write_text("0" * 64)
    monkeypatch.setenv("ADHERENCE_WEIGHTS_PATH", str(bad))
    with pytest.raises(edge_model.ModelIntegrityError):
        with TestClient(create_app(None, TOKEN)):
            pass


@pytest.mark.negative
def test_pinned_hash_is_enforced_at_startup(monkeypatch):
    monkeypatch.setenv("ADHERENCE_WEIGHTS_SHA256", "f" * 64)
    with pytest.raises(edge_model.ModelIntegrityError, match="pinned"):
        with TestClient(create_app(None, TOKEN)):
            pass


@pytest.mark.negative
def test_missing_user_id_is_rejected(client):
    body = payload()
    del body["userId"]
    assert post(client, body).status_code == 422


@pytest.mark.negative
@pytest.mark.parametrize("uid", ["", "has space", "a/b", "x" * 65])
def test_invalid_user_id_is_rejected(client, uid):
    assert post(client, payload(userId=uid)).status_code == 422


@pytest.mark.negative
def test_missing_as_of_is_rejected(client):
    body = payload()
    del body["asOf"]
    assert post(client, body).status_code == 422


@pytest.mark.negative
def test_invalid_status_is_rejected(client):
    body = payload()
    body["schedules"][0]["status"] = "TAKEN"
    assert post(client, body).status_code == 422


@pytest.mark.negative
@pytest.mark.parametrize("field", ["medicationName", "doseNotes", "skipReason"])
def test_sensitive_fields_are_rejected_not_ignored(client, field):
    body = payload()
    target = body["medicines"][0] if field == "medicationName" else body["schedules"][0]
    target[field] = "Aspirin 75mg, felt dizzy"
    assert post(client, body).status_code == 422


@pytest.mark.negative
def test_validation_errors_never_echo_submitted_values(client):
    body = payload()
    body["schedules"][0]["doseNotes"] = "SECRET-NOTE-TEXT"
    text = post(client, body).text
    assert "SECRET-NOTE-TEXT" not in text


@pytest.mark.negative
def test_unknown_top_level_field_is_rejected(client):
    assert post(client, payload(extra="x")).status_code == 422


@pytest.mark.negative
def test_malformed_datetime_is_rejected(client):
    body = payload()
    body["schedules"][0]["scheduledDateTime"] = "yesterday-ish"
    assert post(client, body).status_code == 422


@pytest.mark.negative
def test_too_many_schedules_are_rejected(client):
    body = payload(days=1)
    body["schedules"] = body["schedules"][:1] * 5001
    assert post(client, body).status_code == 422


@pytest.mark.negative
def test_unsupported_snooze_is_rejected(client):
    assert post(client, payload(currentSnoozeMin=7)).status_code == 422


@pytest.mark.negative
def test_negative_stock_is_rejected(client):
    meds = [{"medicineId": "M1", "timesPerDay": 2, "currentStock": -1}]
    assert post(client, payload(medicines=meds)).status_code == 422


@pytest.mark.negative
def test_zero_times_per_day_is_rejected(client):
    meds = [{"medicineId": "M1", "timesPerDay": 0}]
    assert post(client, payload(medicines=meds)).status_code == 422


@pytest.mark.negative
def test_unknown_stock_is_accepted(client):
    meds = [{"medicineId": "M1", "timesPerDay": 2, "currentStock": None}]
    r = post(client, payload(medicines=meds))
    assert r.status_code == 200 and r.json()["features"]["days_of_stock_left"] == 365.0


@pytest.mark.negative
def test_malformed_json_is_rejected(client):
    r = client.post(URL, content="{not json", headers={**AUTH,
                    "Content-Type": "application/json"})
    assert r.status_code == 422


@pytest.mark.negative
def test_wrong_body_type_is_rejected(client):
    assert post(client, [1, 2, 3]).status_code == 422


@pytest.mark.negative
def test_null_schedules_are_rejected(client):
    assert post(client, payload(schedules=None)).status_code == 422


@pytest.mark.negative
def test_missing_logs_return_unreliable_score_without_escalation(client):
    body = post(client, payload(schedules=[])).json()
    assert body["hasHistory"] is False
    assert body["caregiverAlert"] is None
    assert body["warnings"]


@pytest.mark.negative
def test_only_future_schedules_count_as_no_history(client):
    body = payload("MISSED")
    for s in body["schedules"]:
        s["scheduledDateTime"] = (AS_OF + timedelta(days=3)).isoformat()
    r = post(client, body)
    assert r.status_code == 200 and r.json()["hasHistory"] is False


@pytest.mark.negative
def test_mixed_timezone_offsets_are_accepted(client):
    body = payload()
    body["schedules"][0]["scheduledDateTime"] = "2026-10-10T08:00:00+05:30"
    body["schedules"][1]["scheduledDateTime"] = "2026-10-10T20:00:00+00:00"
    body["schedules"][0]["takenAt"] = None
    assert post(client, body).status_code == 200


@pytest.mark.negative
def test_timezone_aware_as_of_is_accepted(client):
    assert post(client, payload(asOf="2026-10-11T00:00:00+05:30")).status_code == 200


@pytest.mark.negative
def test_wrong_http_method_is_rejected(client):
    assert client.get(URL, headers=AUTH).status_code == 405


@pytest.mark.negative
def test_unknown_route_returns_404(client):
    assert client.post("/api/v1/adherence/other", json={}, headers=AUTH).status_code == 404


@pytest.mark.negative
def test_interactive_docs_are_not_exposed(client):
    for path in ("/docs", "/redoc", "/openapi.json"):
        assert client.get(path).status_code == 404


# ---------------------------------------------------------- stock-forecast

def forecast_payload(**overrides):
    as_of = datetime(2026, 10, 30)
    doses = [
        {"day": (as_of - timedelta(days=i)).isoformat() + "Z",
         "status": "TAKEN_ON_TIME", "amount": 1.0}
        for i in range(14)
    ]
    body = {
        "medicineId": "opaque-1",
        "currentStock": 30.0,
        "lead_time_days": 2.0,
        "asOf": as_of.isoformat() + "Z",
        "doses": doses,
        "planned_daily_amount": 1.0,
    }
    body.update(overrides)
    return body


def post_forecast(client, body, headers=AUTH):
    return client.post(FORECAST_URL, json=body, headers=headers)


def test_stock_forecast_valid_request(client):
    r = post_forecast(client, forecast_payload())
    assert r.status_code == 200
    body = r.json()
    assert set(body) == {
        "medicineId", "p10", "p50", "p90", "refill_by",
        "urgency", "has_history", "warnings"}
    assert body["has_history"] is True
    assert body["p10"] <= body["p50"] <= body["p90"]
    assert body["refill_by"] is not None
    assert datetime.strptime(body["refill_by"], "%Y-%m-%d")
    assert body["urgency"] in {"LOW", "MEDIUM", "HIGH", "CRITICAL"}


@pytest.mark.negative
def test_stock_forecast_untrusted_cohort_field_is_rejected(client):
    assert post_forecast(client, forecast_payload(cohort="regular")).status_code == 422


@pytest.mark.negative
def test_stock_forecast_missing_token_is_rejected(client):
    r = client.post(FORECAST_URL, json=forecast_payload())
    assert r.status_code == 401
    assert r.headers["www-authenticate"] == "Bearer"
    assert r.json()["error"] == "UNAUTHORIZED"


@pytest.mark.negative
@pytest.mark.parametrize("header", [
    "Bearer wrong-token-wrong-token-1234", "Bearer ", "Bearer", TOKEN,
    f"Basic {TOKEN}", f"Bearer {TOKEN}x"])
def test_stock_forecast_bad_token_is_rejected(client, header):
    assert post_forecast(client, forecast_payload(), {"Authorization": header}).status_code == 401


@pytest.mark.negative
def test_stock_forecast_future_dose_is_rejected(client):
    body = forecast_payload(doses=[{
        "day": "2026-10-31T00:00:00Z", "status": "TAKEN_ON_TIME", "amount": 1.0}])
    assert post_forecast(client, body).status_code == 422


@pytest.mark.negative
def test_stock_forecast_negative_stock_is_rejected(client):
    assert post_forecast(client, forecast_payload(currentStock=-1.0)).status_code == 422


@pytest.mark.negative
def test_stock_forecast_mixed_naive_and_aware_after_as_of_is_rejected(client):
    body = forecast_payload(
        asOf="2026-10-30T00:00:00",
        doses=[{"day": "2026-10-30T01:00:00+00:00", "status": "TAKEN_ON_TIME", "amount": 1.0}],
    )
    assert post_forecast(client, body).status_code == 422
