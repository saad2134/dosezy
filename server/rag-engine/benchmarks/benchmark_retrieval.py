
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


def load_locale_query(locale):
    """Load exact translated phrases from Android strings.xml."""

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

    return " ".join(
        translations[key] for key in QUERY_KEYS
    )


def main():
    print("Multilingual Locale-Aware Retrieval Benchmark")
    print("=" * 60)

    if not INDEX_DIR.is_dir():
        raise FileNotFoundError(
            f"RAG index not found: {INDEX_DIR}"
        )

    store = load_index(INDEX_DIR)
    embedding_engine = EmbeddingEngine()

    retriever = Retriever(
        store=store,
        embedding_engine=embedding_engine,
    )

    results = []
    timings = []

    for locale in LOCALES:
        query = load_locale_query(locale)

        start = time.perf_counter()

        response = retriever.retrieve(
            query,
            top_k=3,
            locale=locale,
        )

        elapsed = (time.perf_counter() - start) * 1000
        timings.append(elapsed)

        folder = (
            "values" if locale == "en"
            else f"values-{locale}"
        )

        expected_source = (
            f"patient/android/app/src/main/res/"
            f"{folder}/strings.xml"
        )

        source_match = any(
            result.chunk.source == expected_source
            for result in response.results
        )

        locale_match = (
            bool(response.results)
            and all(
                result.chunk.metadata.get("locale") == locale
                for result in response.results
            )
        )

        passed = source_match and locale_match

        results.append({
            "locale": locale,
            "query": query,
            "passed": passed,
            "source_match": source_match,
            "locale_match": locale_match,
            "top_3": [
                {
                    "source": result.chunk.source,
                    "locale": result.chunk.metadata.get("locale"),
                    "score": round(float(result.score), 4),
                }
                for result in response.results
            ],
            "latency_ms": round(elapsed, 3),
        })

        print(
            f"{locale}: {'PASS' if passed else 'FAIL'} "
            f"| {elapsed:.2f} ms"
        )

    passed_count = sum(
        item["passed"] for item in results
    )

    accuracy = passed_count / len(LOCALES) * 100

    report = {
        "benchmark": "locale_aware_android_ui_retrieval",
        "embedding_model": (
            "sentence-transformers/"
            "paraphrase-multilingual-MiniLM-L12-v2"
        ),
        "embedding_dimension": 384,
        "index_chunks": len(store.chunks),
        "retrieval_mode": "locale_filtered",
        "top_k": 3,
        "locale_count": len(LOCALES),
        "query_keys": list(QUERY_KEYS),
        "passed": passed_count,
        "failed": len(LOCALES) - passed_count,
        "top_3_accuracy_percent": round(accuracy, 2),
        "average_latency_ms": round(
            statistics.mean(timings), 3
        ),
        "results": results,
        "scope_note": (
            "Tests locale-filtered retrieval of localized Android "
            "UI resources only. Does not measure cross-language "
            "retrieval or multilingual FAQ relevance."
        ),
    }

    output_path = (
        SERVICE_ROOT / "benchmarks"
        / "retrieval_benchmark_results.json"
    )

    output_path.write_text(
        json.dumps(report, indent=2, ensure_ascii=False),
        encoding="utf-8",
    )

    print("=" * 60)
    print(f"Passed: {passed_count}/{len(LOCALES)}")
    print(f"Top-3 accuracy: {accuracy:.2f}%")
    print(
        f"Average latency: "
        f"{statistics.mean(timings):.2f} ms"
    )
    print(f"Report saved: {output_path}")

    if passed_count != len(LOCALES):
        raise SystemExit(
            "FAIL: One or more locale retrieval checks failed."
        )

    print("\nPASS: All locale retrieval checks passed.")


if __name__ == "__main__":
    main()
