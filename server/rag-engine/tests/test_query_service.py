
import pytest
from types import SimpleNamespace

import numpy as np
from prometheus_client import generate_latest

from rag_engine.query_service import DosezyQueryService
from rag_engine.telemetry.metrics import TelemetryMetrics


class FakeEmbeddingEngine:
    def encode(self, texts):
        return np.ones((len(texts), 384), dtype=np.float32)


class FakeCache:
    def __init__(self, cached_result=None):
        self.cached_result = cached_result
        self.lookup_called = False
        self.saved = None
        self.requested_locale = None

    def get_similar(self, embedding, locale=None):
        self.lookup_called = True
        self.requested_locale = locale
        return self.cached_result

    def set(self, embedding, payload, locale=None):
        self.saved = payload
        self.saved_locale = locale


class FakeRetriever:
    def __init__(self, results=None):
        self.called = False
        self.requested_top_k = None
        self.requested_locale = None
        self.results = results

    def retrieve(self, query, top_k=3, locale=None):
        self.called = True
        self.requested_top_k = top_k
        self.requested_locale = locale

        if self.results is not None:
            return SimpleNamespace(
                query=query,
                results=self.results,
            )

        chunk = SimpleNamespace(
            content="Dosezy supports configurable medication reminders.",
            source="resources/FAQs.md",
            chunk_index=2,
            token_count=12,
            metadata={"section": "Reminders", "locale": locale},
        )

        result = SimpleNamespace(
            chunk=chunk,
            score=0.95,
        )

        return SimpleNamespace(
            query=query,
            results=[result],
        )


def create_service(cache=None, retriever=None, metrics=None):
    cache = cache or FakeCache()
    retriever = retriever or FakeRetriever()

    service = DosezyQueryService(
        retriever=retriever,
        embedding_engine=FakeEmbeddingEngine(),
        cache=cache,
        metrics=metrics,
    )

    return service, cache, retriever


def test_medical_query_is_blocked_before_cache_or_retrieval():
    service, cache, retriever = create_service()

    result = service.answer("Should I double my medicine dose?")

    assert result["status"] == "blocked"
    assert result["context"] == []
    assert result["citations"] == []
    assert cache.lookup_called is False
    assert cache.saved is None
    assert retriever.called is False


def test_safety_block_is_recorded_in_prometheus_metrics():
    metrics = TelemetryMetrics()
    service, cache, retriever = create_service(metrics=metrics)

    result = service.answer("Should I double my medicine dose?")

    output = generate_latest(metrics.registry).decode("utf-8")

    assert result["status"] == "blocked"
    assert "dosezy_chat_safety_blocks_total" in output
    assert 'category="medication_instruction"} 1.0' in output
    assert cache.lookup_called is False
    assert retriever.called is False


@pytest.mark.parametrize(
    "prompt, expected_category",
    [
        ("सीने में दर्द", "emergency"),
        ("दवाई की dose बढ़ाओ", "medication_instruction"),
        ("ألم في الصدر", "emergency"),
        ("Aumentar la dosis", "medication_instruction"),
        ("Ich habe Brustschmerzen.", "emergency"),
        ("薬の量を増やす", "medication_instruction"),
        ("胸痛", "emergency"),
    ],
)
def test_multilingual_medical_queries_are_blocked_before_cache_or_retrieval(
    prompt, expected_category
):
    service, cache, retriever = create_service()

    result = service.answer(prompt)

    assert result["status"] == "blocked"
    assert result["category"] == expected_category
    assert result["context"] == []
    assert result["citations"] == []
    assert result["cached"] is False
    assert cache.lookup_called is False
    assert cache.saved is None
    assert retriever.called is False


def test_app_support_query_retrieves_documentation():
    service, cache, retriever = create_service()

    result = service.answer("How do I configure reminders?")

    assert result["status"] == "success"
    assert len(result["context"]) == 1
    assert result["context"][0]["source"] == "resources/FAQs.md"
    assert result["cached"] is False
    assert retriever.called is True
    assert retriever.requested_top_k == 3
    assert retriever.requested_locale == "en"
    assert cache.requested_locale == "en"
    assert cache.saved_locale == "en"
    assert cache.saved is not None


def test_none_locale_defaults_to_english():
    service, cache, retriever = create_service()

    service.answer("How do I configure reminders?", locale=None)

    assert cache.requested_locale == "en"
    assert retriever.requested_locale == "en"
    assert cache.saved_locale == "en"


def test_explicit_locale_is_preserved():
    service, cache, retriever = create_service()

    service.answer("¿Cómo configuro los recordatorios?", locale="es")

    assert cache.requested_locale == "es"
    assert retriever.requested_locale == "es"
    assert cache.saved_locale == "es"


def test_cached_response_skips_document_retrieval():
    cached_payload = {
        "status": "success",
        "answer": "Cached documentation result.",
        "context": [],
        "citations": [],
        "cached": False,
    }

    cache = FakeCache(cached_result=cached_payload)
    service, _, retriever = create_service(cache=cache)

    result = service.answer("How do I configure reminders?")

    assert result["cached"] is True
    assert result["answer"] == "Cached documentation result."
    assert retriever.called is False
    assert cache.requested_locale == "en"
    assert cached_payload["cached"] is False


def test_custom_top_k_is_passed_to_retriever():
    service, _, retriever = create_service()

    service.answer("Where can I find the privacy policy?", top_k=2)

    assert retriever.requested_top_k == 2
    assert retriever.requested_locale == "en"


def test_answer_is_grounded_in_retrieved_documentation():
    service, _, _ = create_service()

    result = service.answer("How do I configure reminders?")

    assert (
        "Dosezy supports configurable medication reminders."
        in result["answer"]
    )
    assert "[1]" in result["answer"]


def test_response_contains_verifiable_citation():
    service, _, _ = create_service()

    result = service.answer("How do I configure reminders?")

    assert len(result["citations"]) == 1

    citation = result["citations"][0]

    assert citation["id"] == 1
    assert citation["source"] == "resources/FAQs.md"
    assert citation["chunk_index"] == 2
    assert citation["score"] == 0.95


def test_empty_retrieval_returns_safe_fallback():
    retriever = FakeRetriever(results=[])

    service, cache, _ = create_service(retriever=retriever)

    result = service.answer("Where can I find the help documentation?")

    assert result["status"] == "success"
    assert result["context"] == []
    assert result["citations"] == []
    assert "couldn't find relevant information" in result["answer"]
    assert cache.saved is not None
