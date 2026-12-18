
import json

import numpy as np
import pytest

from rag_engine.ingestion.chunker import (
    DocumentChunk,
    MODEL_NAME,
)
from rag_engine.ingestion.embedder import EMBEDDING_DIMENSION
from rag_engine.ingestion.indexer import save_index, load_index
from rag_engine.retrieval.vector_store import VectorStore


def make_store():
    chunk = DocumentChunk(
        content="Dosezy medication reminder documentation",
        source="resources/FAQs.md",
        chunk_index=0,
        token_count=8,
        metadata={
            "source_type": "faq",
            "locale": "en",
        },
    )

    vectors = np.zeros(
        (1, EMBEDDING_DIMENSION),
        dtype=np.float32,
    )
    vectors[0, 0] = 1.0

    store = VectorStore()
    store.add([chunk], vectors)

    return store


def test_index_persistence_round_trip(tmp_path):
    original = make_store()

    save_index(original, tmp_path)
    restored = load_index(tmp_path)

    assert len(restored.chunks) == 1
    assert restored.chunks[0].content == (
        "Dosezy medication reminder documentation"
    )
    assert restored.chunks[0].source == "resources/FAQs.md"
    assert restored.chunks[0].metadata["source_type"] == "faq"
    assert restored.chunks[0].metadata["locale"] == "en"
    np.testing.assert_allclose(restored.vectors, original.vectors)


def test_index_manifest_uses_multilingual_model(tmp_path):
    store = make_store()
    save_index(store, tmp_path)

    manifest = json.loads(
        (tmp_path / "manifest.json").read_text(encoding="utf-8")
    )

    assert MODEL_NAME == (
        "sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2"
    )
    assert manifest["model"] == MODEL_NAME
    assert manifest["embedding_dimension"] == EMBEDDING_DIMENSION
    assert EMBEDDING_DIMENSION == 384


def test_load_rejects_wrong_embedding_model(tmp_path):
    store = make_store()
    save_index(store, tmp_path)

    manifest_path = tmp_path / "manifest.json"
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    manifest["model"] = "sentence-transformers/all-MiniLM-L6-v2"
    manifest_path.write_text(
        json.dumps(manifest),
        encoding="utf-8",
    )

    with pytest.raises(ValueError, match="model"):
        load_index(tmp_path)


def test_load_rejects_wrong_embedding_dimension(tmp_path):
    store = make_store()
    save_index(store, tmp_path)

    manifest_path = tmp_path / "manifest.json"
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    manifest["embedding_dimension"] = 768
    manifest_path.write_text(
        json.dumps(manifest),
        encoding="utf-8",
    )

    with pytest.raises(ValueError, match="dimension"):
        load_index(tmp_path)


def test_load_rejects_missing_index_files(tmp_path):
    with pytest.raises(FileNotFoundError):
        load_index(tmp_path)


def test_load_rejects_incorrect_chunk_count(tmp_path):
    store = make_store()
    save_index(store, tmp_path)

    manifest_path = tmp_path / "manifest.json"
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    manifest["chunk_count"] = 99
    manifest_path.write_text(
        json.dumps(manifest),
        encoding="utf-8",
    )

    with pytest.raises(ValueError, match="chunk count"):
        load_index(tmp_path)


def test_build_index_cli_passes_parsed_root_and_index_dir(
    tmp_path,
    monkeypatch,
):
    import sys
    from rag_engine.ingestion import indexer

    captured = {}

    def fake_build_index(
        root,
        index_dir,
        tokenizer=None,
        embedding_engine=None,
    ):
        captured["root"] = root
        captured["index_dir"] = index_dir
        return make_store(), []

    monkeypatch.setattr(indexer, "build_index", fake_build_index)
    monkeypatch.setattr(
        sys,
        "argv",
        [
            "rag_engine.ingestion.indexer",
            "--root",
            str(tmp_path),
            "--index-dir",
            str(tmp_path / "out"),
        ],
    )

    indexer.main()

    assert captured["root"] == tmp_path.resolve()
    assert captured["index_dir"] == (tmp_path / "out").resolve()
