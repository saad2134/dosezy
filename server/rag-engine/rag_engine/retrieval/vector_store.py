
from dataclasses import dataclass

import numpy as np

from rag_engine.ingestion.chunker import DocumentChunk
from rag_engine.ingestion.embedder import EMBEDDING_DIMENSION


@dataclass
class SearchResult:
    chunk: DocumentChunk
    score: float


class VectorStore:
    """In-memory cosine similarity vector index with locale filtering."""

    def __init__(self):
        self.chunks: list[DocumentChunk] = []
        self.vectors = np.empty(
            (0, EMBEDDING_DIMENSION),
            dtype=np.float32,
        )

    def add(
        self,
        chunks: list[DocumentChunk],
        embeddings: np.ndarray,
    ) -> None:
        embeddings = np.asarray(embeddings, dtype=np.float32)

        if len(chunks) != len(embeddings):
            raise ValueError("Each chunk must have one embedding.")

        if (
            embeddings.ndim != 2
            or embeddings.shape[1] != EMBEDDING_DIMENSION
        ):
            raise ValueError(
                f"Embeddings must have shape (n, {EMBEDDING_DIMENSION})."
            )

        if not np.isfinite(embeddings).all():
            raise ValueError("Embeddings contain invalid values.")

        if not chunks:
            return

        norms = np.linalg.norm(embeddings, axis=1, keepdims=True)

        if np.any(norms == 0):
            raise ValueError("Zero-length embeddings are not supported.")

        normalized = embeddings / norms

        self.chunks.extend(chunks)
        self.vectors = np.vstack([self.vectors, normalized])

    def search(
        self,
        query_embedding: np.ndarray,
        top_k: int = 3,
        locale: str | None = None,
    ) -> list[SearchResult]:
        """Search globally or prioritize chunks matching a locale."""

        if top_k <= 0:
            raise ValueError("top_k must be greater than zero.")

        query = np.asarray(
            query_embedding,
            dtype=np.float32,
        ).reshape(-1)

        if query.shape[0] != EMBEDDING_DIMENSION:
            raise ValueError("Query embedding has an invalid dimension.")

        if not np.isfinite(query).all():
            raise ValueError("Query embedding contains invalid values.")

        norm = np.linalg.norm(query)

        if norm == 0:
            raise ValueError("Query embedding cannot be zero.")

        query = query / norm

        if not self.chunks:
            return []

        # Find chunks matching the requested locale.
        candidate_indices = [
            index
            for index, chunk in enumerate(self.chunks)
            if locale is not None
            and chunk.metadata.get("locale") == locale
        ]

        # Fall back to global search if locale is missing
        # or no chunks exist for the requested locale.
        if not candidate_indices:
            candidate_indices = list(range(len(self.chunks)))

        candidate_vectors = self.vectors[candidate_indices]
        scores = candidate_vectors @ query

        ranked_positions = np.argsort(scores)[::-1][:top_k]

        return [
            SearchResult(
                chunk=self.chunks[candidate_indices[int(position)]],
                score=float(scores[position]),
            )
            for position in ranked_positions
        ]
