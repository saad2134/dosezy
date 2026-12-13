
from typing import Any

from rag_engine.retrieval.engine import Retriever
from rag_engine.safety.guardrails import check_medical_safety
from rag_engine.cache.semantic_cache import SemanticCache


class DosezyQueryService:
    """Safety-first RAG pipeline with grounded answers and citations."""

    def __init__(
        self,
        retriever: Retriever,
        embedding_engine: Any,
        cache: SemanticCache,
        metrics: Any = None,
    ):
        self.retriever = retriever
        self.embedding_engine = embedding_engine
        self.cache = cache
        self.metrics = metrics

    def answer(self, query: str, top_k: int = 3) -> dict:
        # Safety must run before cache lookup or retrieval.
        decision = check_medical_safety(query)

        if not decision.allowed:
            return {
                "status": "blocked",
                "category": decision.category,
                "answer": decision.response,
                "context": [],
                "citations": [],
                "cached": False,
            }

        query_embedding = self.embedding_engine.encode([query])[0]

        cached_result = self.cache.get_similar(query_embedding)

        if self.metrics is not None:
            self.metrics.record_cache_lookup(
                hit=cached_result is not None
            )

        if cached_result is not None:
            result = dict(cached_result)
            result["cached"] = True
            return result

        retrieval = self.retriever.retrieve(query, top_k=top_k)

        context = []
        citations = []
        answer_sections = []

        for index, search_result in enumerate(
            retrieval.results,
            start=1,
        ):
            chunk = search_result.chunk
            content = chunk.content.strip()

            context.append({
                "content": content,
                "source": chunk.source,
                "chunk_index": getattr(chunk, "chunk_index", None),
                "score": float(search_result.score),
                "metadata": chunk.metadata,
            })

            citations.append({
                "id": index,
                "source": chunk.source,
                "chunk_index": getattr(chunk, "chunk_index", None),
                "score": float(search_result.score),
            })

            if content:
                answer_sections.append(f"{content} [{index}]")

        if answer_sections:
            answer_text = (
                "Based on the available Dosezy documentation:\n\n"
                + "\n\n".join(answer_sections)
            )
        else:
            answer_text = (
                "I couldn't find relevant information in the "
                "available Dosezy documentation. "
                "Please check the official Dosezy help resources."
            )

        response = {
            "status": "success",
            "query": query,
            "answer": answer_text,
            "context": context,
            "citations": citations,
            "cached": False,
        }

        self.cache.set(query_embedding, response)

        return response
