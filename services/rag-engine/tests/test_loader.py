
from pathlib import Path

from rag_engine.ingestion.loader import (
    extract_astro_text,
    load_source_documents,
)


def test_loads_configured_documents(tmp_path: Path):
    source = tmp_path / "resources" / "FAQs.md"
    source.parent.mkdir(parents=True)
    source.write_text(
        "# Dosezy FAQ\nHow do reminders work?",
        encoding="utf-8",
    )

    documents, missing = load_source_documents(tmp_path)

    assert len(documents) == 1
    assert documents[0].path == "resources/FAQs.md"
    assert documents[0].source_type == "faq"
    assert "How do reminders work?" in documents[0].content
    assert "resources/FAQs.md" not in missing


def test_reports_missing_documents(tmp_path: Path):
    documents, missing = load_source_documents(tmp_path)

    assert documents == []
    assert len(missing) == 6


def test_preserves_source_metadata(tmp_path: Path):
    source = tmp_path / "api" / "openapi.yaml"
    source.parent.mkdir(parents=True)
    source.write_text("openapi: 3.0.0", encoding="utf-8")

    documents, _ = load_source_documents(tmp_path)

    assert documents[0].source_type == "api_schema"
    assert documents[0].metadata["format"] == "yaml"


def test_extract_astro_text_removes_markup_and_frontmatter():
    source = """---
import Layout from '../layouts/Layout.astro';
---
<html>
<script>const secret = "ignore";</script>
<style>.hidden { color: red; }</style>
<h1>Privacy Policy</h1>
<p>Dosezy stores data locally.</p>
</html>
"""

    result = extract_astro_text(source)

    assert "Privacy Policy" in result
    assert "Dosezy stores data locally." in result
    assert "<h1>" not in result
    assert "const secret" not in result
    assert ".hidden" not in result
    assert "import Layout" not in result


def test_extract_astro_text_preserves_readable_content():
    source = (
        "<section><h2>Data Privacy</h2>"
        "<p>Offline by default.</p></section>"
    )

    result = extract_astro_text(source)

    assert "Data Privacy" in result
    assert "Offline by default." in result
