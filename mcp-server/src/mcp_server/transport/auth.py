"""Inbound bearer authentication for the streamable-HTTP transport.

Pure-ASGI middleware wrapping the FastMCP HTTP app: every request requires a
``Authorization: Bearer <token>`` header compared in constant time against
``MCP_INBOUND_TOKEN``. Probe routes ``/health/*`` stay open; ``/metrics``
stays behind the gate unless ``MCP_METRICS_PUBLIC=true``.

Rejection surfaces a generic 401 — the token, the path, and the client's
headers are never echoed back.
"""

from __future__ import annotations

import hmac
import logging
from typing import Any

from pydantic import SecretStr
from starlette.responses import JSONResponse
from starlette.types import Receive, Scope, Send

logger = logging.getLogger(__name__)

_HEALTH_PREFIX = "/health/"


class InboundAuthMiddleware:
    """ASGI middleware enforcing a static bearer credential on HTTP requests."""

    def __init__(
        self, app: Any, *, token: SecretStr, metrics_public: bool = False
    ) -> None:
        self._app = app
        self._expected = token.get_secret_value().encode("utf-8")
        self._metrics_public = metrics_public

    def _exempt(self, path: str) -> bool:
        if path.startswith(_HEALTH_PREFIX):
            return True
        return self._metrics_public and path == "/metrics"

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if scope["type"] != "http":
            await self._app(scope, receive, send)
            return
        path = str(scope.get("path", ""))
        if self._exempt(path):
            await self._app(scope, receive, send)
            return
        headers = {
            k.lower(): v for k, v in scope.get("headers", [])
        }
        presented = headers.get(b"authorization", b"").decode("latin-1")
        valid = presented.startswith("Bearer ") and hmac.compare_digest(
            presented[len("Bearer "):].encode("latin-1"), self._expected
        )
        if not valid:
            logger.warning(
                "inbound request rejected",
                extra={"event": "inbound_auth_denied", "method": scope.get("method")},
            )
            response = JSONResponse({"detail": "unauthorized"}, status_code=401)
            await response(scope, receive, send)
            return
        await self._app(scope, receive, send)
