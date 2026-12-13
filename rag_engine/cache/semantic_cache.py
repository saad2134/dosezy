
import json
import time
import uuid
import threading

import numpy as np
import redis
from redis.exceptions import RedisError

from rag_engine.ingestion.embedder import EMBEDDING_DIMENSION


DEFAULT_THRESHOLD = 0.92
DEFAULT_TTL = 86400
CACHE_PREFIX = "dosezy:semantic_cache:"


class SemanticCache:
    """Redis-backed semantic cache with a vectorized in-memory index."""

    def __init__(
        self,
        client: redis.Redis,
        threshold: float = DEFAULT_THRESHOLD,
        ttl: int = DEFAULT_TTL,
        index_version: str = "v1",
    ):
        if not 0.0 < threshold <= 1.0:
            raise ValueError("Threshold must be between 0 and 1.")

        if ttl <= 0:
            raise ValueError("TTL must be greater than zero.")

        self.client = client
        self.threshold = threshold
        self.ttl = ttl
        self.index_version = index_version
        self.prefix = f"{CACHE_PREFIX}{index_version}:"

        self._entries = {}
        self._lock = threading.RLock()

        self._load_index()

    def _normalize(self, embedding: np.ndarray) -> np.ndarray:
        vector = np.asarray(embedding, dtype=np.float32).reshape(-1)

        if vector.shape[0] != EMBEDDING_DIMENSION:
            raise ValueError("Embedding has an invalid dimension.")

        if not np.isfinite(vector).all():
            raise ValueError("Embedding contains invalid values.")

        norm = np.linalg.norm(vector)

        if norm == 0:
            raise ValueError("Embedding cannot be zero.")

        return vector / norm

    def _load_index(self) -> None:
        """Load existing Redis entries into memory once at initialization."""

        try:
            for key in self.client.scan_iter(match=f"{self.prefix}*"):
                record = self.client.hgetall(key)

                if not record:
                    continue

                vector = np.asarray(
                    json.loads(record["embedding"]),
                    dtype=np.float32,
                )

                if vector.shape != (EMBEDDING_DIMENSION,):
                    continue

                if not np.isfinite(vector).all():
                    continue

                payload = json.loads(record["payload"])
                remaining_ttl = self.client.ttl(key)

                if remaining_ttl == -2:
                    continue

                if remaining_ttl == -1:
                    remaining_ttl = self.ttl

                expires_at = time.monotonic() + remaining_ttl

                with self._lock:
                    self._entries[key] = (
                        vector,
                        payload,
                        expires_at,
                    )

        except (
            RedisError,
            ValueError,
            KeyError,
            TypeError,
            AttributeError,
        ):
            # Redis is optional: startup must continue if unavailable.
            return

    def _remove_expired(self) -> None:
        """Remove expired entries from the in-memory index."""

        now = time.monotonic()

        expired = [
            key
            for key, (_, _, expires_at) in self._entries.items()
            if expires_at <= now
        ]

        for key in expired:
            self._entries.pop(key, None)

    def get_similar(
        self,
        embedding: np.ndarray,
    ) -> dict | None:
        """Find the most similar cached response using vectorized search."""

        query = self._normalize(embedding)

        with self._lock:
            self._remove_expired()

            if not self._entries:
                return None

            keys = list(self._entries.keys())

            matrix = np.vstack([
                self._entries[key][0]
                for key in keys
            ])

            similarities = matrix @ query

            best_index = int(np.argmax(similarities))
            best_similarity = float(similarities[best_index])

            if best_similarity < self.threshold:
                return None

            # Return a fresh copy so callers cannot mutate the cache.
            return json.loads(
                json.dumps(self._entries[keys[best_index]][1])
            )

    def set(
        self,
        embedding: np.ndarray,
        payload: dict,
    ) -> None:
        """Persist a response and synchronize the in-memory vector index."""

        vector = self._normalize(embedding)
        key = f"{self.prefix}{uuid.uuid4().hex}"

        try:
            serialized_embedding = json.dumps(vector.tolist())
            serialized_payload = json.dumps(payload)

            self.client.hset(
                key,
                mapping={
                    "embedding": serialized_embedding,
                    "payload": serialized_payload,
                },
            )

            self.client.expire(key, self.ttl)

            expires_at = time.monotonic() + self.ttl

            with self._lock:
                self._entries[key] = (
                    vector,
                    json.loads(serialized_payload),
                    expires_at,
                )

        except (
            RedisError,
            TypeError,
            ValueError,
            AttributeError,
        ):
            # Continue without caching if Redis or serialization fails.
            return

    def invalidate(self) -> int:
        """Delete all Redis cache versions and clear this local index."""

        deleted = 0

        try:
            for key in self.client.scan_iter(
                match=f"{CACHE_PREFIX}*"
            ):
                deleted += self.client.delete(key)

        except (RedisError, AttributeError):
            pass

        finally:
            with self._lock:
                self._entries.clear()

        return deleted
