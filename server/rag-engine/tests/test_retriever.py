
from pathlib import Path
import shutil

import numpy as np
import pytest

from rag_engine.ingestion.chunker import DocumentChunk
from rag_engine.ingestion.embedder import EmbeddingEngine
from rag_engine.ingestion.loader import ingest_sources
from rag_engine.retrieval.engine import Retriever
from rag_engine.retrieval.vector_store import VectorStore


class FakeEmbeddingEngine:
    def encode(self, texts):
        vectors = np.zeros((len(texts), 384), dtype=np.float32)
        vectors[:, 0] = 1.0
        return vectors


def make_chunk(content, index, locale=None):
    metadata = {"source_type": "faq"}

    if locale is not None:
        metadata["locale"] = locale

    return DocumentChunk(
        content=content,
        source="resources/FAQs.md",
        chunk_index=index,
        token_count=20,
        metadata=metadata,
    )


def make_retriever():
    store = VectorStore()

    chunks = [
        make_chunk("Medication reminder settings", 0),
        make_chunk("How to configure alarms", 1),
        make_chunk("Account profile information", 2),
        make_chunk("Privacy and data protection", 3),
    ]

    vectors = np.zeros((4, 384), dtype=np.float32)
    vectors[0, 0] = 1.0
    vectors[1, 1] = 1.0
    vectors[2, 2] = 1.0
    vectors[3, 3] = 1.0

    store.add(chunks, vectors)

    return Retriever(store, FakeEmbeddingEngine())


def make_multilingual_retriever():
    store = VectorStore()

    chunks = [
        make_chunk("English medication settings", 0, "en"),
        make_chunk("Hindi medication settings", 1, "hi"),
        make_chunk("Another Hindi help section", 2, "hi"),
        make_chunk("French medication settings", 3, "fr"),
    ]

    vectors = np.zeros((4, 384), dtype=np.float32)
    vectors[:, 0] = 1.0

    store.add(chunks, vectors)

    return Retriever(store, FakeEmbeddingEngine())


def test_retrieves_top_three_results():
    retriever = make_retriever()

    response = retriever.retrieve("How do medication reminders work?")

    assert response.query == "How do medication reminders work?"
    assert len(response.results) == 3
    assert response.results[0].chunk.content == (
        "Medication reminder settings"
    )
    assert response.results[0].score == pytest.approx(1.0)


def test_retrieval_preserves_source_metadata():
    retriever = make_retriever()

    response = retriever.retrieve("Medication reminders")

    first_result = response.results[0]

    assert first_result.chunk.source == "resources/FAQs.md"
    assert first_result.chunk.metadata["source_type"] == "faq"


def test_retrieves_only_requested_locale():
    retriever = make_multilingual_retriever()

    response = retriever.retrieve(
        "Medication settings",
        locale="hi",
    )

    assert len(response.results) == 2
    assert all(
        result.chunk.metadata["locale"] == "hi"
        for result in response.results
    )


def test_locale_is_normalized():
    retriever = make_multilingual_retriever()

    response = retriever.retrieve(
        "Medication settings",
        locale=" HI ",
    )

    assert len(response.results) == 2
    assert all(
        result.chunk.metadata["locale"] == "hi"
        for result in response.results
    )


def test_unknown_locale_falls_back_to_global_search():
    retriever = make_multilingual_retriever()

    response = retriever.retrieve(
        "Medication settings",
        locale="ja",
    )

    assert len(response.results) == 3


def test_rejects_empty_query():
    retriever = make_retriever()

    with pytest.raises(ValueError, match="empty"):
        retriever.retrieve("   ")


def test_rejects_invalid_top_k():
    retriever = make_retriever()

    with pytest.raises(ValueError, match="top_k"):
        retriever.retrieve("Medication reminders", top_k=0)


def test_rejects_empty_locale():
    retriever = make_retriever()

    with pytest.raises(ValueError, match="Locale"):
        retriever.retrieve("Medication reminders", locale=" ")


@pytest.mark.parametrize(
    "locale, query",
    [
        ("ar", "أدوية اليوم الجرعات القادمة لا توجد جرعات مجدولة اليوم."),
        ("bn", "আজকের ওষুধসমূহ পরবর্তী ডোজ আজকের জন্য কোনো ডোজ নির্ধারিত নেই।"),
    ],
)
def test_arabic_and_bengali_ui_retrieval_outranks_localized_docs(
    tmp_path: Path,
    locale: str,
    query: str,
):
    repo_root = Path(__file__).resolve().parents[3]
    xml_rel = Path(
        f"patient/android/app/src/main/res/values-{locale}/strings.xml"
    )
    faq_rel = Path(f"resources/locales/{locale}/FAQs.md")
    manual_rel = Path(f"resources/locales/{locale}/UserManual.md")

    for rel in (xml_rel, faq_rel, manual_rel):
        dst = tmp_path / rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(repo_root / rel, dst)

    chunks, _ = ingest_sources(tmp_path)
    engine = EmbeddingEngine()
    vectors = engine.encode([chunk.content for chunk in chunks])

    store = VectorStore()
    store.add(chunks, vectors)
    retriever = Retriever(store, engine)

    response = retriever.retrieve(query, top_k=3, locale=locale)

    assert len(response.results) == 3
    assert all(
        r.chunk.metadata.get("locale") == locale for r in response.results
    )
    assert any(
        r.chunk.source == xml_rel.as_posix() for r in response.results
    )
