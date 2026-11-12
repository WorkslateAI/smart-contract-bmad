"""In-process per-tool metrics registry (Story 6.9).

Records call counts, error counts, and cumulative latency per tool. Exposed as
JSON over the ``/metrics`` HTTP route. An optional OpenTelemetry hook is
reserved via ``MCP_OTEL_ENABLED`` and disabled by default — wiring a real
exporter is a deployment concern.
"""

from __future__ import annotations

import threading
import time
from dataclasses import dataclass, field


@dataclass
class ToolMetrics:
    calls: int = 0
    errors: int = 0
    total_latency_seconds: float = 0.0
    last_latency_seconds: float = 0.0


@dataclass
class MetricsRegistry:
    """Thread-safe registry of per-tool call metrics."""

    _tools: dict[str, ToolMetrics] = field(default_factory=dict)
    _lock: threading.Lock = field(default_factory=threading.Lock)

    def record(self, tool: str, latency_seconds: float, *, error: bool) -> None:
        with self._lock:
            stats = self._tools.setdefault(tool, ToolMetrics())
            stats.calls += 1
            stats.errors += int(error)
            stats.total_latency_seconds += latency_seconds
            stats.last_latency_seconds = latency_seconds

    def snapshot(self) -> dict[str, dict[str, float | int]]:
        with self._lock:
            return {
                name: {
                    "calls": stats.calls,
                    "errors": stats.errors,
                    "total_latency_seconds": round(stats.total_latency_seconds, 6),
                    "last_latency_seconds": round(stats.last_latency_seconds, 6),
                }
                for name, stats in self._tools.items()
            }


class timed_call:
    """Context manager that records latency + error outcome for a tool call."""

    def __init__(self, registry: MetricsRegistry, tool: str) -> None:
        self._registry = registry
        self._tool = tool
        self._error = True  # assume failure until cleared
        self._start = 0.0

    def __enter__(self) -> timed_call:
        self._start = time.monotonic()
        return self

    def success(self) -> None:
        self._error = False

    def __exit__(self, *exc_info: object) -> None:
        self._registry.record(
            self._tool, time.monotonic() - self._start, error=self._error
        )
