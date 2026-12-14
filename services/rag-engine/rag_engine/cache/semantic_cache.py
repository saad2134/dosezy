
import heapq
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
INITIAL_CAPACITY = 16


class SemanticCache:
    """Redis-backed semantic cache with an efficient in-memory vector index."""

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
        self._expiry_heap = []

        self._capacity = INITIAL_CAPACITY
        self._size = 0
        self._keys = []
        self._matrix = np.empty(
            (self._capacity, EMBEDDING_DIMENSION),
            dtype=np.float32,
        )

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

    def _ensure_capacity(self) -> None:
        """Grow the matrix geometrically when it becomes full."""

        if self._size < self._capacity:
            return

        new_capacity = self._capacity * 2

        expanded = np.empty(
            (new_capacity, EMBEDDING_DIMENSION),
            dtype=np.float32,
        )

        expanded[:self._size] = self._matrix[:self._size]

        self._matrix = expanded
        self._capacity = new_capacity

    def _add_entry(
        self,
        key: str,
        vector: np.ndarray,
        payload: dict,
        expires_at: float,
    ) -> None:
        """Add an entry to the matrix and synchronize its indexes."""

        self._ensure_capacity()

        row = self._size
        self._matrix[row] = vector
        self._keys.append(key)

        self._entries[key] = (
            row,
            payload,
            expires_at,
        )

        heapq.heappush(
            self._expiry_heap,
            (expires_at, key),
        )

        self._size += 1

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

                norm = np.linalg.norm(vector)

                if norm == 0:
                    continue

                vector = vector / norm

                payload = json.loads(record["payload"])
                remaining_ttl = self.client.ttl(key)

                if remaining_ttl == -2 or remaining_ttl == 0:
                    continue

                if remaining_ttl == -1:
                    remaining_ttl = self.ttl

                expires_at = time.monotonic() + remaining_ttl

                with self._lock:
                    self._add_entry(
                        key,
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
        """Remove expired entries using the expiry heap."""

        now = time.monotonic()
        removed = False

        while self._expiry_heap and self._expiry_heap[0][0] <= now:
            expires_at, key = heapq.heappop(self._expiry_heap)

            entry = self._entries.get(key)

            if entry is None:
                continue

            if entry[2] != expires_at:
                continue

            del self._entries[key]
            removed = True

        if not removed:
            return

        # Compact only when expiration actually removes entries.
        active_keys = []
        active_vectors = []

        for key in self._keys:
            if key is None:
                continue

            entry = self._entries.get(key)

            if entry is None:
                continue

            active_keys.append(key)
            active_vectors.append(self._matrix[entry[0]].copy())

        self._size = len(active_keys)
        self._keys = active_keys

        for row, key in enumerate(self._keys):
            _, payload, expires_at = self._entries[key]
            self._entries[key] = (row, payload, expires_at)

        if self._size:
            self._matrix[:self._size] = np.asarray(
                active_vectors,
                dtype=np.float32,
            )

        self._capacity = max(INITIAL_CAPACITY, self._size)

        compacted = np.empty(
            (self._capacity, EMBEDDING_DIMENSION),
            dtype=np.float32,
        )

        if self._size:
            compacted[:self._size] = self._matrix[:self._size]

        self._matrix = compacted

    def get_similar(
        self,
        embedding: np.ndarray,
    ) -> dict | None:
        """Find the most similar cached response using the reusable matrix."""

        query = self._normalize(embedding)

        with self._lock:
            self._remove_expired()

            if self._size == 0:
                return None

            similarities = self._matrix[:self._size] @ query

            best_index = int(np.argmax(similarities))
            best_similarity = float(similarities[best_index])

            if best_similarity < self.threshold:
                return None

            key = self._keys[best_index]
            payload = self._entries[key][1]

            # Return a fresh copy so callers cannot mutate the cache.
            return json.loads(json.dumps(payload))

    def set(
        self,
        embedding: np.ndarray,
        payload: dict,
    ) -> None:
        """Persist a response and incrementally update the vector index."""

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
                self._remove_expired()

                self._add_entry(
                    key,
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
                self._expiry_heap.clear()
                self._keys.clear()
                self._size = 0
                self._capacity = INITIAL_CAPACITY
                self._matrix = np.empty(
                    (self._capacity, EMBEDDING_DIMENSION),
                    dtype=np.float32,
                )

        return deleted
