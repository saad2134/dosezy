
from pathlib import Path

from rag_engine.ingestion.chunker import ANDROID_STRINGS_CHUNK_SIZE
from rag_engine.ingestion.loader import (
    extract_android_strings,
    extract_astro_text,
    ingest_sources,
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


def test_extract_android_strings_strips_resource_ids_and_unescapes(tmp_path: Path):
    xml_path = tmp_path / "strings.xml"
    xml_path.write_text(
        '<resources>\n'
        '  <string name="home_todays_meds">Today\\\'s Meds</string>\n'
        '  <string name="ar_phrase">أدوية اليوم</string>\n'
        '  <string name="bn_phrase">আজকের ওষুধসমূহ</string>\n'
        '</resources>\n',
        encoding="utf-8",
    )

    extracted = extract_android_strings(xml_path)

    assert extracted.splitlines() == [
        "Today's Meds",
        "أدوية اليوم",
        "আজকের ওষুধসমূহ",
    ]
    assert "home_todays_meds" not in extracted
    assert "ar_phrase" not in extracted
    assert "bn_phrase" not in extracted


def test_ingest_sources_indexes_arabic_and_bengali_with_locale_metadata(
    tmp_path: Path,
):
    for locale, text in [
        ("ar", '<resources><string name="home_todays_meds">أدوية اليوم</string></resources>'),
        ("bn", '<resources><string name="home_todays_meds">আজকের ওষুধসমূহ</string></resources>'),
    ]:
        xml_file = (
            tmp_path / "patient" / "android" / "app" / "src" / "main"
            / "res" / f"values-{locale}" / "strings.xml"
        )
        xml_file.parent.mkdir(parents=True, exist_ok=True)
        xml_file.write_text(text, encoding="utf-8")

        doc_dir = tmp_path / "resources" / "locales" / locale
        doc_dir.mkdir(parents=True, exist_ok=True)
        (doc_dir / "FAQs.md").write_text(f"# FAQ {locale}\nContent", encoding="utf-8")
        (doc_dir / "UserManual.md").write_text(f"# Manual {locale}\nContent", encoding="utf-8")

    chunks, _ = ingest_sources(tmp_path)

    ar_xml = [
        c for c in chunks
        if c.source == "patient/android/app/src/main/res/values-ar/strings.xml"
    ]
    bn_xml = [
        c for c in chunks
        if c.source == "patient/android/app/src/main/res/values-bn/strings.xml"
    ]

    assert len(ar_xml) == 1
    assert ar_xml[0].metadata["locale"] == "ar"
    assert ar_xml[0].metadata["source_type"] == "android_strings"
    assert ar_xml[0].content == "أدوية اليوم"
    assert ar_xml[0].token_count <= ANDROID_STRINGS_CHUNK_SIZE

    assert len(bn_xml) == 1
    assert bn_xml[0].metadata["locale"] == "bn"
    assert bn_xml[0].metadata["source_type"] == "android_strings"
    assert bn_xml[0].content == "আজকের ওষুধসমূহ"
    assert bn_xml[0].token_count <= ANDROID_STRINGS_CHUNK_SIZE
