
from dataclasses import dataclass

from rag_engine.ingestion.embedder import EmbeddingEngine
from rag_engine.retrieval.vector_store import SearchResult, VectorStore


@dataclass
class RetrievalResponse:
    query: str
    results: list[SearchResult]


class Retriever:
    """Retrieve documentation using locale-aware semantic similarity."""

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
    ) -> RetrievalResponse:

        if not isinstance(query, str) or not query.strip():
            raise ValueError("Query must not be empty.")

        if top_k <= 0:
            raise ValueError("top_k must be greater than zero.")

        if locale is not None:
            if not isinstance(locale, str) or not locale.strip():
                raise ValueError("Locale must be a non-empty string.")

            locale = locale.strip().lower()

        query = query.strip()

        query_embedding = self.embedding_engine.encode([query])[0]

        results = self.store.search(
            query_embedding=query_embedding,
            top_k=top_k,
            locale=locale,
        )

        return RetrievalResponse(
            query=query,
            results=results,
        )
