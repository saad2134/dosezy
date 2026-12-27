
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
    """Redis-backed semantic cache with locale-aware vector matching."""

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
        self._locales = {}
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

    @staticmethod
    def _normalize_locale(locale: str | None) -> str | None:
        if locale is None:
            return None

        if not isinstance(locale, str) or not locale.strip():
            raise ValueError("Locale must be a non-empty string.")

        return locale.strip().lower()

    def _ensure_capacity(self) -> None:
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
        locale: str | None = None,
    ) -> None:
        self._ensure_capacity()

        row = self._size
        self._matrix[row] = vector
        self._keys.append(key)

        self._entries[key] = (row, payload, expires_at)
        self._locales[key] = locale

        heapq.heappush(self._expiry_heap, (expires_at, key))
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
                stored_locale = record.get("locale") or None

                with self._lock:
                    self._add_entry(
                        key,
                        vector,
                        payload,
                        expires_at,
                        stored_locale,
                    )

        except (
            RedisError,
            ValueError,
            KeyError,
            TypeError,
            AttributeError,
        ):
            return

    def _remove_expired(self) -> None:
        """Remove expired entries using the expiry heap."""
        now = time.monotonic()
        removed = False

        while self._expiry_heap and self._expiry_heap[0][0] <= now:
            expires_at, key = heapq.heappop(self._expiry_heap)
            entry = self._entries.get(key)

            if entry is None or entry[2] != expires_at:
                continue

            del self._entries[key]
            self._locales.pop(key, None)
            removed = True

        if not removed:
            return

        active_keys = []
        active_vectors = []

        for key in self._keys:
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
        locale: str | None = None,
    ) -> dict | None:
        """Find a similar cached response within the requested locale."""
        query = self._normalize(embedding)
        locale = self._normalize_locale(locale)

        with self._lock:
            self._remove_expired()

            candidate_indices = [
                index
                for index, key in enumerate(self._keys)
                if self._locales.get(key) == locale
            ]

            if not candidate_indices:
                return None

            candidate_vectors = self._matrix[candidate_indices]
            similarities = candidate_vectors @ query

            best_position = int(np.argmax(similarities))
            best_similarity = float(similarities[best_position])

            if best_similarity < self.threshold:
                return None

            best_index = candidate_indices[best_position]
            key = self._keys[best_index]
            payload = self._entries[key][1]

            return json.loads(json.dumps(payload))

    def set(
        self,
        embedding: np.ndarray,
        payload: dict,
        locale: str | None = None,
    ) -> None:
        """Persist a response with its locale metadata."""
        vector = self._normalize(embedding)
        locale = self._normalize_locale(locale)
        key = f"{self.prefix}{uuid.uuid4().hex}"

        try:
            serialized_embedding = json.dumps(vector.tolist())
            serialized_payload = json.dumps(payload)

            self.client.hset(
                key,
                mapping={
                    "embedding": serialized_embedding,
                    "payload": serialized_payload,
                    "locale": locale or "",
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
                    locale,
                )

        except (
            RedisError,
            TypeError,
            ValueError,
            AttributeError,
        ):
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
                self._locales.clear()
                self._expiry_heap.clear()
                self._keys.clear()
                self._size = 0
                self._capacity = INITIAL_CAPACITY
                self._matrix = np.empty(
                    (self._capacity, EMBEDDING_DIMENSION),
                    dtype=np.float32,
                )

        return deleted
