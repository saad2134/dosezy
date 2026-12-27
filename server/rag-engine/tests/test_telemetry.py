from collections import deque
from time import monotonic

import pytest
from fastapi.testclient import TestClient
from prometheus_client import generate_latest

from rag_engine.telemetry.app import create_app
from rag_engine.telemetry.metrics import TelemetryMetrics


class FakeQueryService:
    def answer(self, query, locale="en"):
        return {
            "status": "success",
            "query": query,
            "answer": "Dosezy supports configurable reminders. [1]",
            "context": [
                {
                    "content": "Dosezy supports configurable reminders.",
                    "source": "resources/FAQs.md",
                    "chunk_index": 2,
                    "score": 0.95,
                    "metadata": {"section": "Reminders"},
                }
            ],
            "citations": [
                {
                    "id": 1,
                    "source": "resources/FAQs.md",
                    "chunk_index": 2,
                    "score": 0.95,
                }
            ],
            "cached": False,
        }


def test_health_endpoint():
    app = create_app(FakeQueryService())

    response = TestClient(app).get("/health")

    assert response.status_code == 200
    assert response.json() == {"status": "healthy"}


def test_query_endpoint():
    app = create_app(FakeQueryService())

    response = TestClient(app).post(
        "/query",
        json={"query": "How do I configure reminders?"},
    )

    assert response.status_code == 200
    assert response.json()["status"] == "success"


def test_query_endpoint_returns_citations():
    app = create_app(FakeQueryService())

    response = TestClient(app).post(
        "/query",
        json={"query": "How do I configure reminders?"},
    )

    assert response.status_code == 200

    data = response.json()

    assert "citations" in data
    assert len(data["citations"]) == 1
    assert data["citations"][0]["id"] == 1
    assert data["citations"][0]["source"] == "resources/FAQs.md"
    assert data["citations"][0]["chunk_index"] == 2
    assert data["citations"][0]["score"] == 0.95


def test_query_endpoint_accepts_supported_locale():
    app = create_app(FakeQueryService())

    response = TestClient(app).post(
        "/query",
        json={
            "query": "¿Cómo configuro los recordatorios?",
            "locale": "es",
        },
    )

    assert response.status_code == 200
    assert response.json()["status"] == "success"


def test_empty_query_is_rejected():
    app = create_app(FakeQueryService())

    response = TestClient(app).post(
        "/query",
        json={"query": ""},
    )

    assert response.status_code == 422


def test_query_length_limit_is_enforced():
    app = create_app(FakeQueryService())

    response = TestClient(app).post(
        "/query",
        json={"query": "a" * 2001},
    )

    assert response.status_code == 422


def test_metrics_endpoint_exposes_prometheus_metrics():
    app = create_app(FakeQueryService())

    client = TestClient(app)
    client.get("/health")
    client.post("/query", json={"query": "Test query"})

    response = client.get("/metrics")

    assert response.status_code == 200
    assert "dosezy_chat_requests_total" in response.text
    assert "dosezy_chat_latency_seconds_bucket" in response.text
    assert "dosezy_chat_cache_lookups_total" in response.text
    assert "dosezy_chat_cache_hits_total" in response.text
    assert "dosezy_chat_safety_blocks_total" in response.text


def test_cache_metrics_record_lookup_and_hits():
    metrics = TelemetryMetrics()

    metrics.record_cache_lookup(hit=True)
    metrics.record_cache_lookup(hit=False)
    metrics.record_cache_lookup(hit=True)

    output = generate_latest(metrics.registry).decode("utf-8")

    assert "dosezy_chat_cache_lookups_total 3.0" in output
    assert "dosezy_chat_cache_hits_total 2.0" in output
    assert "dosezy_cache_hit_ratio" not in output


def test_safety_block_metrics_record_category():
    metrics = TelemetryMetrics()

    metrics.record_safety_block("medication_instruction")
    metrics.record_safety_block("emergency")

    output = generate_latest(metrics.registry).decode("utf-8")

    assert (
        'dosezy_chat_safety_blocks_total{category="medication_instruction"} 1.0'
        in output
    )
    assert (
        'dosezy_chat_safety_blocks_total{category="emergency"} 1.0'
        in output
    )


def test_cors_allows_production_website_origin():
    app = create_app(FakeQueryService())
    client = TestClient(app)

    response = client.options(
        "/query",
        headers={
            "Origin": "https://dosezy.app",
            "Access-Control-Request-Method": "POST",
            "Access-Control-Request-Headers": "content-type",
        },
    )

    assert response.status_code == 200
    assert response.headers["access-control-allow-origin"] == (
        "https://dosezy.app"
    )
    assert "POST" in response.headers["access-control-allow-methods"]


def test_cors_rejects_untrusted_origin():
    app = create_app(FakeQueryService())
    client = TestClient(app)

    response = client.options(
        "/query",
        headers={
            "Origin": "https://untrusted.example",
            "Access-Control-Request-Method": "POST",
            "Access-Control-Request-Headers": "content-type",
        },
    )

    assert response.status_code == 400
    assert "access-control-allow-origin" not in response.headers


def test_query_rate_limit_returns_429(monkeypatch):
    monkeypatch.setenv("RAG_RATE_LIMIT_REQUESTS", "2")
    monkeypatch.setenv("RAG_RATE_LIMIT_WINDOW_SECONDS", "60")

    app = create_app(FakeQueryService())
    client = TestClient(app)

    first = client.post("/query", json={"query": "First query"})
    second = client.post("/query", json={"query": "Second query"})
    third = client.post("/query", json={"query": "Third query"})

    assert first.status_code == 200
    assert second.status_code == 200
    assert third.status_code == 429
    assert third.json()["detail"] == (
        "Too many requests. Please try again later."
    )
    assert "Retry-After" in third.headers
    assert int(third.headers["Retry-After"]) > 0


def test_health_remains_available_after_query_rate_limit(monkeypatch):
    monkeypatch.setenv("RAG_RATE_LIMIT_REQUESTS", "1")
    monkeypatch.setenv("RAG_RATE_LIMIT_WINDOW_SECONDS", "60")

    app = create_app(FakeQueryService())
    client = TestClient(app)

    first = client.post("/query", json={"query": "First query"})
    blocked = client.post("/query", json={"query": "Second query"})
    health = client.get("/health")

    assert first.status_code == 200
    assert blocked.status_code == 429
    assert health.status_code == 200
    assert health.json() == {"status": "healthy"}

def test_rate_limited_requests_are_recorded_in_prometheus(monkeypatch):
    monkeypatch.setenv("RAG_RATE_LIMIT_REQUESTS", "2")
    monkeypatch.setenv("RAG_RATE_LIMIT_WINDOW_SECONDS", "60")

    metrics = TelemetryMetrics()
    app = create_app(FakeQueryService(), metrics=metrics)
    client = TestClient(app)

    client.post("/query", json={"query": "First query"})
    client.post("/query", json={"query": "Second query"})
    blocked = client.post("/query", json={"query": "Third query"})

    assert blocked.status_code == 429

    output = generate_latest(metrics.registry).decode("utf-8")

    assert (
        'dosezy_chat_requests_total{endpoint="/query",method="POST",status="429"} 1.0'
        in output
    )

def test_rate_limiter_removes_stale_ip_history(monkeypatch):
    monkeypatch.setenv("RAG_RATE_LIMIT_WINDOW_SECONDS", "60")

    app = create_app(FakeQueryService())
    history = app.state.request_history

    for index in range(1023):
        history[f"stale-{index}"] = deque([0.0])

    history["active-ip"] = deque([monotonic()])

    response = TestClient(app).post(
        "/query",
        json={"query": "Cleanup test"},
    )

    assert response.status_code == 200
    assert "stale-0" not in history
    assert "active-ip" in history
    assert "testclient" in history
