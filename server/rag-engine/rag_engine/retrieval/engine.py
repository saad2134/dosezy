
from dataclasses import dataclass

from rag_engine.ingestion.embedder import EmbeddingEngine
from rag_engine.retrieval.vector_store import SearchResult, VectorStore


@dataclass
class RetrievalResponse:
    query: str
    results: list[SearchResult]


class Retriever:
    """Retrieve documentation using locale and optional source filtering."""

    def __init__(
        self,
        store: VectorStore,
        embedding_engine: EmbeddingEngine,
    ):
        self.store = store
        self.embedding_engine = embedding_engine

    def retrieve(
        self,
        query: str,
        top_k: int = 3,
        locale: str | None = None,
        source_types: set[str] | None = None,
    ) -> RetrievalResponse:

        if not isinstance(query, str) or not query.strip():
            raise ValueError("Query must not be empty.")

        if top_k <= 0:
            raise ValueError("top_k must be greater than zero.")

        if locale is not None:
            if not isinstance(locale, str) or not locale.strip():
                raise ValueError("Locale must be a non-empty string.")

            locale = locale.strip().lower()

        if source_types is not None:
            if (
                not isinstance(source_types, set)
                or not source_types
                or not all(
                    isinstance(source_type, str) and source_type.strip()
                    for source_type in source_types
                )
            ):
                raise ValueError(
                    "source_types must be a non-empty set of strings."
                )

            source_types = {
                source_type.strip().lower()
                for source_type in source_types
            }

        query = query.strip()
        query_embedding = self.embedding_engine.encode([query])[0]

        results = self.store.search(
            query_embedding=query_embedding,
            top_k=top_k,
            locale=locale,
            source_types=source_types,
            query_text=query,
        )

        return RetrievalResponse(
            query=query,
            results=results,
        )
