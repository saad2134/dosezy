
import os
from time import perf_counter
from typing import Any, Literal

from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import Response
from pydantic import BaseModel, Field
from prometheus_client import CONTENT_TYPE_LATEST, generate_latest

from rag_engine.telemetry.metrics import TelemetryMetrics


SupportedLocale = Literal[
    "en", "ar", "bn", "de", "es", "fr",
    "hi", "it", "ja", "pt", "ru", "zh",
]


class QueryRequest(BaseModel):
    """Request body for a multilingual documentation-support query."""

    query: str = Field(
        min_length=1,
        max_length=2000,
        description="A Dosezy application-support question.",
        examples=["How can I manage my medication reminders?"],
    )

    locale: SupportedLocale | None = Field(
        default=None,
        description="Optional response and retrieval locale.",
        examples=["en", "hi", "ar"],
    )


def create_app(
    query_service: Any,
    metrics: TelemetryMetrics | None = None,
) -> FastAPI:
    metrics = metrics or TelemetryMetrics()

    app = FastAPI(
        title="Dosezy RAG Service",
        version="1.0.0",
        description=(
            "Safety-first multilingual retrieval-augmented service "
            "for Dosezy application documentation. It checks medical "
            "safety, performs locale-aware semantic caching, retrieves "
            "relevant documentation, and returns grounded answers "
            "with source citations."
        ),
        openapi_tags=[
            {
                "name": "Health",
                "description": "Service health checks.",
            },
            {
                "name": "Retrieval",
                "description": (
                    "Multilingual, safety-filtered documentation "
                    "retrieval with grounded answers and citations."
                ),
            },
            {
                "name": "Monitoring",
                "description": "Prometheus application metrics.",
            },
        ],
    )

    allowed_origins = [
        origin.strip().rstrip("/")
        for origin in os.getenv(
            "RAG_CORS_ORIGINS",
            "https://dosezy.app,http://localhost:4321,http://127.0.0.1:4321",
        ).split(",")
        if origin.strip()
    ]

    app.add_middleware(
        CORSMiddleware,
        allow_origins=allowed_origins,
        allow_credentials=False,
        allow_methods=["GET", "POST", "OPTIONS"],
        allow_headers=["Content-Type"],
    )

    app.state.metrics = metrics
    app.state.query_service = query_service

    @app.middleware("http")
    async def collect_http_metrics(request, call_next):
        start = perf_counter()
        status_code = 500

        route = request.scope.get("route")
        endpoint = getattr(route, "path", request.url.path)

        try:
            response = await call_next(request)
            status_code = response.status_code
            return response
        finally:
            elapsed = perf_counter() - start

            metrics.requests.labels(
                method=request.method,
                endpoint=endpoint,
                status=str(status_code),
            ).inc()

            metrics.request_latency.labels(
                method=request.method,
                endpoint=endpoint,
            ).observe(elapsed)

    @app.get(
        "/health",
        tags=["Health"],
        summary="Check service health",
        description="Returns the current health status of the RAG service.",
    )
    async def health():
        return {"status": "healthy"}

    @app.get(
        "/metrics",
        tags=["Monitoring"],
        summary="Prometheus metrics",
        description="Exposes application telemetry in Prometheus format.",
    )
    async def prometheus_metrics():
        return Response(
            content=generate_latest(metrics.registry),
            media_type=CONTENT_TYPE_LATEST,
        )

    @app.post(
        "/query",
        tags=["Retrieval"],
        summary="Get a grounded multilingual Dosezy support answer",
        description=(
            "Checks medical safety before cache lookup or retrieval. "
            "Unsafe requests return a blocked response. Allowed requests "
            "use locale-aware semantic caching and documentation retrieval. "
            "An optional locale can be supplied from the 12 supported "
            "languages. Answers are extractive and grounded in retrieved "
            "source chunks with citations. This endpoint does not "
            "currently use an integrated generative LLM."
        ),
        response_description=(
            "Returns a safety-blocked response or a grounded answer "
            "with supporting documentation and citations."
        ),
    )
    async def query_endpoint(request: QueryRequest):
        """Run safety checks, caching, retrieval and answer synthesis."""
        if request.locale is None:
            return query_service.answer(request.query)

        return query_service.answer(
            request.query,
            locale=request.locale,
        )

    return app
