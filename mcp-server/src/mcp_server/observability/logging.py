"""Structured JSON logging with a propagated correlation identifier (Story 6.9).

Log records never contain credentials, tokens, request bodies, or response
bodies — call sites pass only bounded metadata (method, path, status, counts).
"""

from __future__ import annotations

import contextvars
import json
import logging
import sys
import uuid

_correlation_id: contextvars.ContextVar[str] = contextvars.ContextVar(
    "mcp_correlation_id", default="-"
)


def new_correlation_id() -> str:
    """Start a new correlation scope and return its id."""
    cid = uuid.uuid4().hex
    _correlation_id.set(cid)
    return cid


def get_correlation_id() -> str:
    return _correlation_id.get()


class JsonFormatter(logging.Formatter):
    """Minimal JSON-lines formatter; appends the correlation id to every record."""

    def format(self, record: logging.LogRecord) -> str:
        payload: dict[str, object] = {
            "ts": self.formatTime(record, "%Y-%m-%dT%H:%M:%S%z"),
            "level": record.levelname,
            "logger": record.name,
            "msg": record.getMessage(),
            "correlation_id": get_correlation_id(),
        }
        for key in ("tool", "method", "path", "status", "event", "action"):
            value = getattr(record, key, None)
            if value is not None:
                payload[key] = value
        return json.dumps(payload, separators=(",", ":"), default=str)


def configure_logging(*, json_output: bool = True, level: str = "INFO") -> None:
    """Configure root logging once at startup."""
    handler = logging.StreamHandler(sys.stderr)
    handler.setFormatter(
        JsonFormatter() if json_output else logging.Formatter("%(levelname)s %(name)s %(message)s")
    )
    root = logging.getLogger()
    root.handlers.clear()
    root.addHandler(handler)
    root.setLevel(level.upper())
