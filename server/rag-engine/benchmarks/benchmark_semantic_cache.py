
import json
import statistics
import time
import uuid

import fakeredis
import numpy as np

from rag_engine.cache.semantic_cache import (
    CACHE_PREFIX,
    DEFAULT_THRESHOLD,
    SemanticCache,
)


ENTRY_COUNT = 10_000
LOOKUP_COUNT = 100
DIMENSION = 384
CACHE_VERSION = "multilingual-v2"


def create_vectors(count):
    rng = np.random.default_rng(42)

    vectors = rng.normal(
        size=(count, DIMENSION)
    ).astype(np.float32)

    vectors /= np.linalg.norm(
        vectors,
        axis=1,
        keepdims=True,
    )

    return vectors


def benchmark_old_lookup(client, query, threshold):
    """Measure the previous Redis SCAN + HGETALL approach."""

    best_payload = None
    best_similarity = -1.0

    for key in client.scan_iter(
        match=f"{CACHE_PREFIX}{CACHE_VERSION}:*"
    ):
        record = client.hgetall(key)

        if not record:
            continue

        vector = np.asarray(
            json.loads(record["embedding"]),
            dtype=np.float32,
        )

        similarity = float(query @ vector)

        if similarity > best_similarity:
            best_similarity = similarity
            best_payload = record["payload"]

    if best_similarity >= threshold and best_payload:
        return json.loads(best_payload)

    return None


def average_lookup_time(lookup, queries):
    timings = []

    for query in queries:
        start = time.perf_counter()
        lookup(query)
        timings.append(
            (time.perf_counter() - start) * 1000
        )

    return statistics.mean(timings)


def main():
    print("Semantic Cache Benchmark")
    print("=" * 45)
    print(f"Cache entries: {ENTRY_COUNT:,}")
    print(f"Embedding dimension: {DIMENSION}")
    print(f"Cache version: {CACHE_VERSION}")
    print(f"Lookups: {LOOKUP_COUNT}")
    print()

    client = fakeredis.FakeRedis(
        decode_responses=True
    )

    vectors = create_vectors(ENTRY_COUNT)

    print("Preparing Redis dataset...")

    for index, vector in enumerate(vectors):
        key = (
            f"{CACHE_PREFIX}{CACHE_VERSION}:"
            f"{uuid.uuid4().hex}"
        )

        client.hset(
            key,
            mapping={
                "embedding": json.dumps(
                    vector.tolist()
                ),
                "payload": json.dumps({
                    "answer": f"Benchmark response {index}"
                }),
            },
        )

        client.expire(key, 86400)

    print("Redis dataset ready.")

    print("Building multilingual in-memory index...")

    cache = SemanticCache(
        client=client,
        threshold=DEFAULT_THRESHOLD,
        ttl=86400,
        index_version=CACHE_VERSION,
    )

    print(
        f"Loaded entries: {len(cache._entries):,}"
    )

    if len(cache._entries) != ENTRY_COUNT:
        raise RuntimeError(
            "Cache loading failed: expected "
            f"{ENTRY_COUNT} entries, got {len(cache._entries)}."
        )

    queries = create_vectors(LOOKUP_COUNT)

    # Warm up both lookup implementations.
    benchmark_old_lookup(
        client,
        queries[0],
        DEFAULT_THRESHOLD,
    )

    cache.get_similar(queries[0])

    print()
    print("Running old Redis lookup benchmark...")

    old_time = average_lookup_time(
        lambda query: benchmark_old_lookup(
            client,
            query,
            DEFAULT_THRESHOLD,
        ),
        queries,
    )

    print("Running in-memory lookup benchmark...")

    new_time = average_lookup_time(
        cache.get_similar,
        queries,
    )

    print()
    print("=" * 45)
    print("BENCHMARK RESULTS")
    print("=" * 45)

    print(f"Old Redis lookup: {old_time:.3f} ms")
    print(f"New memory lookup: {new_time:.3f} ms")

    if new_time > 0:
        speedup = old_time / new_time
        print(f"Speed improvement: {speedup:.2f}x")

    print("=" * 45)


if __name__ == "__main__":
    main()
