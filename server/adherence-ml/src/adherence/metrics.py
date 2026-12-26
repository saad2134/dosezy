"""Minimal, thread-safe Prometheus text exposition metrics (stdlib only).

Tracks request counts, inference latency histograms, stock-forecast cold-start,
urgency, and regime counters, plus SHA-256 metadata gauges for loaded JSON
weights. No patient identifiers or request payloads are ever recorded as labels.
"""
from __future__ import annotations

import threading

LATENCY_BUCKETS: tuple[float, ...] = (
    0.001, 0.002, 0.005, 0.01, 0.02, 0.05, 0.1, 0.25, 0.5, 1.0,
)
_URGENCY_LABELS = ("LOW", "MEDIUM", "HIGH", "CRITICAL")
_REGIME_LABELS = ("regular", "high-skip", "fractional-dose", "PRN-heavy", "pooled")


def _escape_label(value: str) -> str:
    return value.replace("\\", "\\\\").replace("\n", "\\n").replace('"', '\\"')


class MetricsRegistry:
    """Thread-safe in-memory registry formatted as Prometheus 0.0.4 text."""

    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._requests: dict[tuple[str, str], int] = {}
        self._hist_buckets: dict[str, list[int]] = {}
        self._hist_sum: dict[str, float] = {}
        self._hist_count: dict[str, int] = {}
        self._cold_starts: int = 0
        self._urgency: dict[str, int] = {label: 0 for label in _URGENCY_LABELS}
        self._regime: dict[str, int] = {label: 0 for label in _REGIME_LABELS}
        self._model_info: dict[str, str] = {}

    def set_model_info(self, model_name: str, sha256_hex: str) -> None:
        with self._lock:
            self._model_info[model_name] = sha256_hex

    def record_request(self, endpoint: str, status_code: int) -> None:
        key = (endpoint, str(status_code))
        with self._lock:
            self._requests[key] = self._requests.get(key, 0) + 1

    def observe_latency(self, endpoint: str, duration_seconds: float) -> None:
        duration = max(0.0, float(duration_seconds))
        with self._lock:
            buckets = self._hist_buckets.get(endpoint)
            if buckets is None:
                buckets = [0] * (len(LATENCY_BUCKETS) + 1)
                self._hist_buckets[endpoint] = buckets
            for idx, bound in enumerate(LATENCY_BUCKETS):
                if duration <= bound:
                    buckets[idx] += 1
            buckets[-1] += 1  # +Inf
            self._hist_sum[endpoint] = self._hist_sum.get(endpoint, 0.0) + duration
            self._hist_count[endpoint] = self._hist_count.get(endpoint, 0) + 1

    def record_forecast(self, *, urgency: str, regime: str, has_history: bool) -> None:
        with self._lock:
            if not has_history:
                self._cold_starts += 1
            if urgency in self._urgency:
                self._urgency[urgency] += 1
            else:
                self._urgency[urgency] = 1
            regime_key = regime if regime in self._regime else "pooled"
            self._regime[regime_key] = self._regime.get(regime_key, 0) + 1

    def render(self) -> str:
        with self._lock:
            lines: list[str] = [
                "# HELP adherence_model_info Loaded JSON weight file metadata (value is always 1).",
                "# TYPE adherence_model_info gauge",
            ]
            for name in sorted(self._model_info):
                escaped_name = _escape_label(name)
                escaped_sha = _escape_label(self._model_info[name])
                lines.append(
                    f'adherence_model_info{{model="{escaped_name}",sha256="{escaped_sha}"}} 1'
                )

            lines.extend([
                "# HELP adherence_requests_total "
                "Total HTTP requests handled by endpoint and status.",
                "# TYPE adherence_requests_total counter",
            ])
            for (endpoint, status_code), count in sorted(self._requests.items()):
                ep = _escape_label(endpoint)
                sc = _escape_label(status_code)
                lines.append(
                    f'adherence_requests_total{{endpoint="{ep}",status_code="{sc}"}} {count}'
                )

            lines.extend([
                "# HELP adherence_inference_latency_seconds "
                "Inference latency histogram in seconds.",
                "# TYPE adherence_inference_latency_seconds histogram",
            ])
            for endpoint in sorted(self._hist_buckets):
                ep = _escape_label(endpoint)
                buckets = self._hist_buckets[endpoint]
                for idx, bound in enumerate(LATENCY_BUCKETS):
                    lines.append(
                        f'adherence_inference_latency_seconds_bucket'
                        f'{{endpoint="{ep}",le="{bound}"}} {buckets[idx]}'
                    )
                lines.append(
                    f'adherence_inference_latency_seconds_bucket'
                    f'{{endpoint="{ep}",le="+Inf"}} {buckets[-1]}'
                )
                lines.append(
                    f'adherence_inference_latency_seconds_sum{{endpoint="{ep}"}} '
                    f'{self._hist_sum[endpoint]:.6f}'
                )
                lines.append(
                    f'adherence_inference_latency_seconds_count{{endpoint="{ep}"}} '
                    f'{self._hist_count[endpoint]}'
                )

            lines.extend([
                "# HELP adherence_stock_forecast_cold_start_total "
                "Stock forecasts using the cold-start fallback path.",
                "# TYPE adherence_stock_forecast_cold_start_total counter",
                f"adherence_stock_forecast_cold_start_total {self._cold_starts}",
                "# HELP adherence_stock_forecast_urgency_total "
                "Stock forecasts returned by urgency tier.",
                "# TYPE adherence_stock_forecast_urgency_total counter",
            ])
            for urgency in sorted(self._urgency):
                u = _escape_label(urgency)
                lines.append(
                    f'adherence_stock_forecast_urgency_total{{urgency="{u}"}} '
                    f'{self._urgency[urgency]}'
                )

            lines.extend([
                "# HELP adherence_stock_forecast_regime_total "
                "Stock forecasts routed by observed volatility regime.",
                "# TYPE adherence_stock_forecast_regime_total counter",
            ])
            for regime in sorted(self._regime):
                r = _escape_label(regime)
                lines.append(
                    f'adherence_stock_forecast_regime_total{{regime="{r}"}} '
                    f'{self._regime[regime]}'
                )

        return "\n".join(lines) + "\n"
