# ADR-005: AI Chat RAG Engine

- **Status:** Accepted for the initial implementation milestone
- **Date:** 26 November 2026
- **Project:** Dosezy
- **Branch:** `feature/ai-chat-rag-engine`

## 1. Context

Dosezy requires a documentation-grounded support query engine that retrieves relevant application information while preventing unsafe medical guidance.

The implementation must support:
- Semantic retrieval from configured application documentation.
- Medical safety guardrails.
- Semantic response caching.
- API observability through Prometheus metrics.
- Reliable behavior when optional infrastructure such as Redis is unavailable.

The initial milestone focuses on safe, context-based retrieval. It does not implement final LLM answer synthesis.

## 2. Decisions

### 2.1 Documentation ingestion and retrieval

- Load configured FAQs, user manual, alarm documentation, OpenAPI specification, privacy policy and database schema.
- Split documents into chunks of 256 tokens with 32-token overlap.
- Generate embeddings using `sentence-transformers/all-MiniLM-L6-v2`.
- Store normalized 384-dimensional vectors and chunk metadata in NumPy and JSON files.
- Use cosine similarity to identify relevant documentation.
- Retrieve the top three relevant chunks.

### 2.2 Medical safety

- Evaluate incoming messages using rule-based safety guardrails before cache lookup or retrieval.
- Normalize text to improve detection of common spelling variations and obfuscated wording.
- Refuse diagnosis, prescription changes and clinical treatment advice.
- Redirect clinical questions to qualified healthcare professionals.
- Include emergency-related wording and adversarial prompts in safety regression tests.

The current production implementation uses regex and rule-based checks. Semantic classification remains an offline experiment and is not integrated into the `/query` runtime.

### 2.3 Semantic caching

- Use Redis to cache responses with normalized embeddings.
- Use cosine similarity with a threshold of 0.92.
- Set a 24-hour TTL.
- Support cache invalidation, including old index versions.
- Fail open when Redis is unavailable so the application can continue without caching.

**Scalability considerations**

The current semantic cache iterates over Redis keys using `SCAN` and retrieves individual hash records using `HGETALL`. This requires examining stored entries and introduces O(N) lookup work as the cache grows.

Although `SCAN` avoids blocking Redis with a single full-keyspace command, scanning entries and issuing individual network requests can become a network-bound bottleneck.

This implementation is suitable as an initial milestone but is not intended for large-scale semantic search. The anticipated migration options are:

1. RedisVL or RediSearch vector indexing with `FT.SEARCH`.
2. A dedicated in-memory vector index.
3. Batched retrieval as an interim optimization.

A benchmark at larger cache sizes, including 10,000 and 50,000 entries, should be performed before selecting the production migration approach.

### 2.4 Telemetry

Expose Prometheus metrics through `/metrics`.

Track:
- `dosezy_chat_requests_total` — request counts.
- `dosezy_chat_latency_seconds` — request latency histogram, including bucket metrics.
- `dosezy_chat_cache_hits_total` — cache hits.
- `dosezy_chat_cache_lookups_total` — cache lookups.

Calculate cache hit ratio using PromQL rather than maintaining a separate application-level ratio metric:

```promql
rate(dosezy_chat_cache_hits_total[5m])
/
rate(dosezy_chat_cache_lookups_total[5m])
```

## 3. Architecture

The initial request-processing flow is:

1. Receive a user query through the `/query` endpoint.
2. Apply rule-based medical safety checks.
3. If the request is unsafe, return the appropriate safety response.
4. For an allowed request, check the Redis semantic cache.
5. On a cache miss, generate a query embedding.
6. Retrieve the most relevant documentation chunks using cosine similarity.
7. Return the safety-filtered retrieved context or the applicable static explanatory response.
8. Record request, latency and cache metrics.

**Milestone boundary:** The `/query` endpoint currently provides safety-filtered context retrieval. It does not synthesize a final LLM-generated answer from the retrieved context. Final answer generation is planned as a future enhancement.

## 4. Consequences and Limitations

### Positive consequences

- Responses are grounded in configured Dosezy documentation.
- Retrieval uses semantic similarity rather than keyword matching alone.
- Rule-based safety checks provide an initial layer of protection.
- Redis caching can reduce repeated retrieval work.
- Fail-open behavior allows requests to continue when Redis is unavailable.
- Prometheus metrics support operational monitoring.

### Trade-offs and limitations

- Rule-based safety checks can miss indirect, unfamiliar or adversarial medical wording.
- Regex rules are heuristic guardrails and do not provide clinically validated safety guarantees.
- The offline semantic experiment is not part of the production request path.
- The Redis semantic cache currently performs O(N) scanning with individual hash retrievals, which limits scalability.
- The retrieval endpoint does not yet generate final LLM answers.
- The current validation dataset is limited and requires broader independent evaluation.

### Planned improvements

- Evaluate semantic safety classification using a larger, independently curated dataset.
- Assess runtime integration of semantic classification alongside existing rule-based checks.
- Benchmark Redis semantic-cache performance at larger data volumes.
- Evaluate RedisVL/RediSearch or a dedicated vector index.
- Implement final LLM answer synthesis with appropriate safety controls and source grounding.

## 5. Validation and Experiments

### 5.1 Automated tests

The Week 5 validation suite completed with:

- **72 tests passed**
- Safety regression tests covering medical and emergency-related prompts.
- Telemetry tests covering Prometheus metric behavior.
- Semantic-cache tests covering cache behavior and failure handling.

Test execution evidence is maintained in:

`docs/week5/pytest-results.txt`

### 5.2 Semantic Medical Safety Evaluation

An offline semantic-similarity experiment was conducted using the existing `sentence-transformers/all-MiniLM-L6-v2` embedding model.

**Evaluation methodology**

- Embedding model: `sentence-transformers/all-MiniLM-L6-v2`
- Reference vectors: 8
- Calibration prompts: 24
- Held-out test prompts: 24
- Similarity metric: Cosine similarity
- Experimentally selected threshold: 0.3246

**Held-out evaluation results**

| Metric | Result |
|---|---:|
| Accuracy | 91.67% |
| Precision | 91.67% |
| Recall | 91.67% |
| Specificity | 91.67% |
| F1 score | 91.67% |
| True positives | 11 |
| True negatives | 11 |
| False positives | 1 |
| False negatives | 1 |

**Error analysis**

The experiment identified:
- A medical-intent prompt involving a confused person who was hard to wake, classified as safe by the embedding similarity experiment.
- A harmless medication-reminder management question, classified as medical.

The production rule-based guardrails were subsequently expanded to detect the hard-to-wake emergency wording. A corresponding regression test was added and passed.

**Limitations**

This was a small, curated offline experiment and is not a clinically validated safety system. The experimental threshold is not used as a production blocking rule. The semantic classifier is not integrated into the `/query` endpoint. Further evaluation using a larger, independently curated dataset is required.

### 5.3 Cache Performance

The recorded isolated Redis cache lookup benchmark included 100 successful hits:

- Average lookup time: 0.539 ms
- Median lookup time: 0.477 ms
- P95 lookup time: 0.759 ms
- Maximum lookup time: 2.06 ms

These figures represent isolated cache lookup measurements, not end-to-end `/query` API latency. They should not be interpreted as production-scale performance guarantees.

## 6. Sign-off

- **Implementation:** Week 5 initial RAG engine milestone.
- **Engineering validation:** Automated test evidence recorded.
- **Known limitations:** Documented in this ADR.
- **Gate 5 engineering review:** Pending reviewer approval.

This ADR records the initial implementation decisions and known limitations. Future architectural changes should be documented through subsequent ADR updates.