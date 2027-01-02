"""Smoke and latency load probe for dosezy-adherence-ml (stdlib only).

Works against a running container or local uvicorn instance:
    python scripts/smoke_load.py --url http://127.0.0.1:8000 --count 200

Reads ADHERENCE_SERVICE_TOKEN from the environment (never hardcoded).
"""
from __future__ import annotations

import argparse
import json
import math
import os
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime, timedelta, timezone


def _request(
    url: str,
    *,
    method: str = "GET",
    token: str | None = None,
    payload: dict | None = None,
    timeout: float = 5.0,
) -> tuple[int, str, float]:
    headers: dict[str, str] = {}
    data: bytes | None = None
    if token is not None:
        headers["Authorization"] = f"Bearer {token}"
    if payload is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(payload).encode("utf-8")
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    started = time.perf_counter()
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            body = resp.read().decode("utf-8")
            return resp.status, body, (time.perf_counter() - started) * 1000.0
    except urllib.error.HTTPError as exc:
        body = exc.read().decode("utf-8", errors="replace")
        return exc.code, body, (time.perf_counter() - started) * 1000.0


def _percentile(values: list[float], pct: float) -> float:
    ordered = sorted(values)
    idx = max(0, min(len(ordered) - 1, math.ceil(len(ordered) * pct) - 1))
    return ordered[idx]


def _score_body() -> dict:
    as_of = datetime(2026, 10, 11)
    schedules = [
        {
            "entryId": f"e{i}",
            "medicineId": "M1",
            "scheduledDateTime": (datetime(2026, 10, 10, 8) - timedelta(days=i)).isoformat(),
            "status": "TAKEN_ON_TIME" if i % 4 else "MISSED",
            "takenAt": (datetime(2026, 10, 10, 8) - timedelta(days=i)).isoformat()
            if i % 4 else None,
        }
        for i in range(14)
    ]
    return {
        "userId": "smoke-user",
        "asOf": as_of.isoformat(),
        "schedules": schedules,
        "medicines": [{"medicineId": "M1", "timesPerDay": 1, "currentStock": 30}],
    }


def _forecast_body() -> dict:
    as_of = datetime(2026, 10, 30, tzinfo=timezone.utc)
    doses = [
        {
            "day": (as_of - timedelta(days=i)).isoformat(),
            "status": "SKIPPED" if i % 10 < 7 else "TAKEN_ON_TIME",
            "amount": float((i % 3) + 1) if i % 10 >= 7 else 1.0,
        }
        for i in range(30)
    ]
    return {
        "medicineId": "opaque-smoke-1",
        "currentStock": 24.0,
        "lead_time_days": 2.0,
        "asOf": as_of.isoformat(),
        "doses": doses,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="Smoke + latency check for dosezy-adherence-ml")
    parser.add_argument("--url", default="http://127.0.0.1:8000", help="Base URL of service")
    parser.add_argument("--count", type=int, default=200, help="Requests per endpoint for load")
    args = parser.parse_args()

    token = os.environ.get("ADHERENCE_SERVICE_TOKEN", "")
    if len(token) < 16:
        print("ADHERENCE_SERVICE_TOKEN must be set (>= 16 chars)", file=sys.stderr)
        return 2

    base = args.url.rstrip("/")

    # Smoke checks
    status, body, _ = _request(f"{base}/health")
    assert status == 200 and json.loads(body).get("status") == "ok", f"/health failed: {status}"
    status, _, _ = _request(f"{base}/api/v1/adherence/score", method="POST", payload=_score_body())
    assert status == 401, f"expected 401 without token on /score, got {status}"
    status, _, _ = _request(f"{base}/metrics")
    assert status == 401, f"expected 401 without token on /metrics, got {status}"
    bad_fc = {**_forecast_body(), "cohort": "regular"}
    status, _, _ = _request(
        f"{base}/api/v1/adherence/stock-forecast", method="POST", token=token, payload=bad_fc
    )
    assert status == 422, f"expected 422 for untrusted cohort field, got {status}"

    # Load probe
    for label, path, payload in (
        ("score", "/api/v1/adherence/score", _score_body()),
        ("stock-forecast", "/api/v1/adherence/stock-forecast", _forecast_body()),
    ):
        latencies: list[float] = []
        for _ in range(args.count):
            code, _, ms = _request(f"{base}{path}", method="POST", token=token, payload=payload)
            if code != 200:
                print(f"{label} returned HTTP {code}", file=sys.stderr)
                return 1
            latencies.append(ms)
        print(
            f"{label}: n={args.count} "
            f"p50={_percentile(latencies, 0.50):.2f}ms "
            f"p95={_percentile(latencies, 0.95):.2f}ms "
            f"p99={_percentile(latencies, 0.99):.2f}ms "
            f"max={max(latencies):.2f}ms"
        )

    # Metrics verification
    status, metrics_text, _ = _request(f"{base}/metrics", token=token)
    assert status == 200, f"/metrics failed: {status}"
    for metric in (
        "adherence_model_info",
        "adherence_requests_total",
        "adherence_inference_latency_seconds_bucket",
        "adherence_stock_forecast_cold_start_total",
        "adherence_stock_forecast_urgency_total",
        "adherence_stock_forecast_regime_total",
    ):
        assert metric in metrics_text, f"missing metric: {metric}"
    print("smoke_load: OK (health, 401/422 guards, load latencies, /metrics verified)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
