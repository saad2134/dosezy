
from rag_engine.ingestion.chunker import (
    ANDROID_STRINGS_CHUNK_SIZE,
    CHUNK_SIZE,
    CHUNK_OVERLAP,
    chunk_lines,
    chunk_text,
    load_tokenizer,
)


def test_chunking_respects_token_limit():
    tokenizer = load_tokenizer()

    text = "Dosezy medication reminder documentation. " * 200

    chunks = chunk_text(
        text=text,
        source_path="resources/FAQs.md",
        tokenizer=tokenizer,
    )

    assert len(chunks) > 1
    assert all(chunk.token_count <= CHUNK_SIZE for chunk in chunks)
    assert all(chunk.source == "resources/FAQs.md" for chunk in chunks)


def test_chunk_overlap_configuration():
    assert CHUNK_SIZE == 96
    assert CHUNK_OVERLAP == 16


def test_empty_text_returns_no_chunks():
    tokenizer = load_tokenizer()

    assert chunk_text("", "empty.md", tokenizer) == []


def test_long_documents_are_not_truncated():
    tokenizer = load_tokenizer()
    text = "Dosezy medication reminder documentation. " * 500

    chunks = chunk_text(
        text=text,
        source_path="long_document.md",
        tokenizer=tokenizer,
    )

    assert len(chunks) > 1
    assert all(0 < chunk.token_count <= CHUNK_SIZE for chunk in chunks)
    assert tokenizer._tokenizer.truncation is None


def test_chunk_lines_preserves_line_boundaries():
    tokenizer = load_tokenizer()
    lines = [
        "أدوية اليوم",
        "الجرعات القادمة",
        "لا توجد جرعات مجدولة اليوم.",
    ] * 12
    text = "\n".join(lines)

    chunks = chunk_lines(
        text=text,
        source_path="patient/android/app/src/main/res/values-ar/strings.xml",
        tokenizer=tokenizer,
    )

    assert len(chunks) > 1
    assert all(0 < c.token_count <= ANDROID_STRINGS_CHUNK_SIZE for c in chunks)
    for chunk in chunks:
        for line in chunk.content.splitlines():
            assert line in lines


def test_chunk_lines_splits_oversized_single_line():
    tokenizer = load_tokenizer()
    long_line = "আজকের জন্য কোনো ডোজ নির্ধারিত নেই। " * 30

    chunks = chunk_lines(
        text=long_line,
        source_path="patient/android/app/src/main/res/values-bn/strings.xml",
        tokenizer=tokenizer,
        max_tokens=32,
    )

    assert len(chunks) > 1
    assert all(0 < c.token_count <= 32 for c in chunks)
