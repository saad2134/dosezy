import json
import statistics
import time
import xml.etree.ElementTree as ET
from pathlib import Path

from rag_engine.ingestion.embedder import EmbeddingEngine
from rag_engine.ingestion.indexer import load_index
from rag_engine.retrieval.engine import Retriever


ROOT = Path(__file__).resolve().parents[3]
SERVICE_ROOT = ROOT / "server" / "rag-engine"
INDEX_DIR = SERVICE_ROOT / "data" / "rag_index"

ANDROID_RESOURCES = (
    ROOT / "patient" / "android" / "app" / "src" / "main" / "res"
)

LOCALES = (
    "en", "ar", "bn", "de", "es", "fr",
    "hi", "it", "ja", "pt", "ru", "zh",
)

QUERY_KEYS = (
    "home_todays_meds",
    "home_upcoming_doses",
    "home_no_doses_today",
)

FAQ_QUESTIONS_PER_LOCALE = 5

QUESTION_ENDINGS = ("?", "\uFF1F", "\u061F")

FAQ_SOURCE_TYPES = {"faq"}

TRAVEL_QUESTION_MARKERS = {
    "en": "time zones",
    "ar": "مناطق زمنية",
    "bn": "টাইম জোন",
    "de": "zeitzonen",
    "es": "zona horaria",
    "fr": "fuseaux horaires",
    "hi": "टाइम ज़ोन",
    "it": "fusi orari",
    "ja": "タイムゾーン",
    "pt": "fusos horários",
    "ru": "часовых поясов",
    "zh": "时区",
}

VERIFIED_MANUAL_REFERENCES = {
    "ar": {29, 30},
    "de": {40, 41},
    "fr": {42, 43},
    "hi": {43, 44},
    "ja": {36, 37},
    "pt": {41},
    "ru": {40},
}


def load_locale_query(locale):
    """Load translated Android UI phrases."""

    folder = "values" if locale == "en" else f"values-{locale}"
    path = ANDROID_RESOURCES / folder / "strings.xml"

    if not path.is_file():
        raise FileNotFoundError(f"Missing resource file: {path}")

    root = ET.parse(path).getroot()
    translations = {}

    for element in root.findall("string"):
        name = element.attrib.get("name")

        if name in QUERY_KEYS:
            translations[name] = "".join(
                element.itertext()
            ).strip()

    missing = set(QUERY_KEYS) - set(translations)

    if missing:
        raise ValueError(
            f"{locale}: missing translations: {sorted(missing)}"
        )

    return " ".join(translations[key] for key in QUERY_KEYS)


def load_faq_questions(chunks, locale):
    """Group all chunks belonging to each localized FAQ question."""

    questions = {}

    faq_chunks = sorted(
        (
            chunk for chunk in chunks
            if chunk.metadata.get("source_type") == "faq"
            and chunk.metadata.get("locale") == locale
        ),
        key=lambda chunk: (chunk.source, chunk.chunk_index),
    )

    for chunk in faq_chunks:
        heading = next(
            (
                line[4:].strip()
                for line in chunk.content.splitlines()
                if line.startswith("### ")
            ),
            None,
        )

        if not heading:
            continue

        ending_positions = [
            heading.find(mark)
            for mark in QUESTION_ENDINGS
            if heading.find(mark) >= 0
        ]

        if not ending_positions:
            continue

        end = min(ending_positions)
        question = heading[:end + 1].strip()

        if len(question) < 8:
            continue

        key = (chunk.source, question)
        expected_chunks = questions.setdefault(key, [])

        if not expected_chunks or (
            expected_chunks[-1].chunk_index != chunk.chunk_index
        ):
            expected_chunks.append(chunk)

    return [
        (question, expected_chunks)
        for (_, question), expected_chunks in list(questions.items())[
            :FAQ_QUESTIONS_PER_LOCALE
        ]
    ]


def evaluate_retrieval(
    retriever,
    query,
    locale,
    expected_chunks=None,
    source_types=None,
):
    """Run retrieval and evaluate locale and FAQ relevance."""

    start = time.perf_counter()

    response = retriever.retrieve(
        query,
        top_k=3,
        locale=locale,
        source_types=source_types,
    )

    elapsed = (time.perf_counter() - start) * 1000

    locale_match = (
        bool(response.results)
        and all(
            result.chunk.metadata.get("locale") == locale
            for result in response.results
        )
    )

    faq_match = None

    if expected_chunks is not None:
        expected_ids = {
            (chunk.source, chunk.chunk_index)
            for chunk in expected_chunks
        }

        faq_match = any(
            result.chunk.metadata.get("locale") == locale
            and result.chunk.metadata.get("source_type") == "faq"
            and (
                result.chunk.source,
                result.chunk.chunk_index,
            ) in expected_ids
            for result in response.results
        )

    passed = locale_match and (
        faq_match if faq_match is not None else bool(response.results)
    )

    return {
        "passed": passed,
        "locale_match": locale_match,
        "faq_match": faq_match,
        "latency_ms": round(elapsed, 3),
        "top_3": [
            {
                "source": result.chunk.source,
                "locale": result.chunk.metadata.get("locale"),
                "source_type": result.chunk.metadata.get("source_type"),
                "chunk_index": result.chunk.chunk_index,
                "score": round(float(result.score), 4),
            }
            for result in response.results
        ],
    }


def main():
    print("Multilingual RAG Retrieval Benchmark")
    print("=" * 60)

    if not INDEX_DIR.is_dir():
        raise FileNotFoundError(f"RAG index not found: {INDEX_DIR}")

    store = load_index(INDEX_DIR)
    embedding_engine = EmbeddingEngine()

    retriever = Retriever(
        store=store,
        embedding_engine=embedding_engine,
    )

    results = []
    timings = []
    faq_counts = {}

    for locale in LOCALES:
        print(f"\n--- {locale} ---")

        ui_query = load_locale_query(locale)

        ui_result = evaluate_retrieval(
            retriever,
            ui_query,
            locale,
        )

        ui_result.update({
            "benchmark_type": "android_ui",
            "locale": locale,
            "query": ui_query,
        })

        results.append(ui_result)
        timings.append(ui_result["latency_ms"])

        print(
            f"Android UI: "
            f"{'PASS' if ui_result['passed'] else 'FAIL'}"
        )

        faq_questions = load_faq_questions(
            store.chunks,
            locale,
        )

        faq_counts[locale] = len(faq_questions)

        if len(faq_questions) < FAQ_QUESTIONS_PER_LOCALE:
            raise ValueError(
                f"{locale}: only {len(faq_questions)} "
                f"complete FAQ questions found"
            )

        for question, expected_chunks in faq_questions:
            faq_result = evaluate_retrieval(
                retriever,
                question,
                locale,
                expected_chunks,
                source_types=FAQ_SOURCE_TYPES,
            )

            faq_result.update({
                "benchmark_type": "localized_faq",
                "locale": locale,
                "query": question,
                "expected_source": expected_chunks[0].source,
                "expected_chunk_indices": [
                    chunk.chunk_index
                    for chunk in expected_chunks
                ],
            })

            results.append(faq_result)
            timings.append(faq_result["latency_ms"])

            print(
                f"FAQ: {'PASS' if faq_result['passed'] else 'FAIL'} "
                f"| {question[:65]}"
            )

    ui_results = [
        item for item in results
        if item["benchmark_type"] == "android_ui"
    ]

    faq_results = [
        item for item in results
        if item["benchmark_type"] == "localized_faq"
    ]

    passed_count = sum(item["passed"] for item in results)
    ui_passed = sum(item["passed"] for item in ui_results)
    faq_passed = sum(item["passed"] for item in faq_results)

    accuracy = passed_count / len(results) * 100
    faq_accuracy = faq_passed / len(faq_results) * 100
    ui_accuracy = ui_passed / len(ui_results) * 100

    report = {
        "benchmark": "multilingual_rag_retrieval",
        "embedding_model": (
            "sentence-transformers/"
            "paraphrase-multilingual-MiniLM-L12-v2"
        ),
        "embedding_dimension": 384,
        "index_chunks": len(store.chunks),
        "retrieval_mode": "locale_filtered",
        "top_k": 3,
        "locale_count": len(LOCALES),
        "faq_questions_per_locale": FAQ_QUESTIONS_PER_LOCALE,
        "faq_questions_found": faq_counts,
        "android_ui": {
            "tests": len(ui_results),
            "passed": ui_passed,
            "accuracy_percent": round(ui_accuracy, 2),
        },
        "localized_faq": {
            "tests": len(faq_results),
            "passed": faq_passed,
            "accuracy_percent": round(faq_accuracy, 2),
            "search_source_types": sorted(FAQ_SOURCE_TYPES),
            "relevance_definition": (
                "At least one expected localized FAQ chunk "
                "must appear in the top 3 results."
            ),
        },
        "total_tests": len(results),
        "passed": passed_count,
        "failed": len(results) - passed_count,
        "top_3_accuracy_percent": round(accuracy, 2),
        "average_latency_ms": round(
            statistics.mean(timings),
            3,
        ),
        "results": results,
    }

    output_path = (
        SERVICE_ROOT
        / "benchmarks"
        / "retrieval_benchmark_results.json"
    )

    output_path.write_text(
        json.dumps(report, indent=2, ensure_ascii=False),
        encoding="utf-8",
    )

    print("\n" + "=" * 60)
    print(f"Android UI: {ui_passed}/{len(ui_results)}")
    print(f"Localized FAQ: {faq_passed}/{len(faq_results)}")
    print(f"Total: {passed_count}/{len(results)}")
    print(f"Top-3 accuracy: {accuracy:.2f}%")
    print(f"FAQ accuracy: {faq_accuracy:.2f}%")
    print(f"Average latency: {statistics.mean(timings):.2f} ms")
    print(f"Report saved: {output_path}")

    if passed_count != len(results):
        raise SystemExit(
            "FAIL: One or more retrieval checks failed."
        )

    print("\nPASS: All multilingual retrieval checks passed.")


if __name__ == "__main__":
    main()