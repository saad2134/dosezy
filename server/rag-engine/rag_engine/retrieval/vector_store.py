from dataclasses import dataclass

import numpy as np

from rag_engine.ingestion.chunker import DocumentChunk
from rag_engine.ingestion.embedder import EMBEDDING_DIMENSION


@dataclass
class SearchResult:
    chunk: DocumentChunk
    score: float


class VectorStore:
    """In-memory cosine similarity index with metadata filtering."""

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

    @staticmethod
    def _tokens(text: str) -> set[str]:
        """Extract multilingual tokens while preserving combining marks."""
        punctuation = ".,!?;:()[]{}\"'।॥؟،؛「」『』（）*`"

        return {
            token.casefold().strip(punctuation)
            for token in text.split()
            if token.casefold().strip(punctuation)
        }

    @classmethod
    def _heading_match(
        cls,
        query_text: str,
        chunk: DocumentChunk,
    ) -> float:
        """Measure query-token coverage in an FAQ heading."""

        heading = next(
            (
                line[4:].strip()
                for line in chunk.content.splitlines()
                if line.startswith("### ")
            ),
            "",
        )

        query_tokens = cls._tokens(query_text)
        heading_tokens = cls._tokens(heading)

        if not query_tokens or not heading_tokens:
            return 0.0

        return len(query_tokens & heading_tokens) / len(query_tokens)

    def search(
        self,
        query_embedding: np.ndarray,
        top_k: int = 3,
        locale: str | None = None,
        source_types: set[str] | None = None,
        query_text: str | None = None,
    ) -> list[SearchResult]:
        """Search using cosine similarity and optional FAQ heading matching."""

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

        candidate_indices = [
            index
            for index, chunk in enumerate(self.chunks)
            if (
                locale is None
                or chunk.metadata.get("locale") == locale
            )
            and (
                source_types is None
                or chunk.metadata.get("source_type") in source_types
            )
        ]

        # Preserve global fallback for ordinary searches with unknown locales.
        if (
            not candidate_indices
            and locale is not None
            and source_types is None
        ):
            candidate_indices = list(range(len(self.chunks)))

        if not candidate_indices:
            return []

        candidate_vectors = self.vectors[candidate_indices]
        cosine_scores = candidate_vectors @ query

        ranking_scores = cosine_scores.copy()

        # Apply heading matching only to explicitly FAQ-filtered searches.
        if (
            query_text
            and source_types is not None
            and "faq" in source_types
        ):
            for position, index in enumerate(candidate_indices):
                chunk = self.chunks[index]

                if chunk.metadata.get("source_type") != "faq":
                    continue

                heading_score = self._heading_match(
                    query_text,
                    chunk,
                )

                ranking_scores[position] = (
                    0.65 * cosine_scores[position]
                    + 0.35 * heading_score
                )

        ranked_positions = np.argsort(ranking_scores)[::-1][:top_k]

        return [
            SearchResult(
                chunk=self.chunks[candidate_indices[int(position)]],
                score=float(cosine_scores[position]),
            )
            for position in ranked_positions
        ]