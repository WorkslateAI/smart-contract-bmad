"""Transport selection and health endpoints (Stories 6.11, 6.12).

The same generated server serves either transport — selected purely by
``MCP_TRANSPORT``. HTTP mode also publishes ``/health/live``,
``/health/ready``, and ``/metrics`` routes for the compose healthcheck.

HTTP requests run under inbound bearer authentication when
``MCP_REQUIRE_INBOUND_AUTH`` is set: the ASGI app is wrapped in
:class:`InboundAuthMiddleware` and served via uvicorn so the gate applies
identically in tests and production. ``/health/*`` stays open for probes;
``/metrics`` follows ``MCP_METRICS_PUBLIC``.
"""

from __future__ import annotations

import logging
from typing import Any

import uvicorn
from fastmcp import FastMCP
from starlette.requests import Request
from starlette.responses import JSONResponse

from mcp_server.config.settings import Settings
from mcp_server.observability.metrics import MetricsRegistry
from mcp_server.transport.auth import InboundAuthMiddleware

logger = logging.getLogger(__name__)


def add_health_routes(mcp: FastMCP, metrics: MetricsRegistry) -> None:
    """Liveness/readiness/metrics routes for the HTTP transport."""

    @mcp.custom_route("/health/live", methods=["GET"], include_in_schema=False)
    async def liveness(request: Request) -> JSONResponse:
        return JSONResponse({"status": "alive"})

    @mcp.custom_route("/health/ready", methods=["GET"], include_in_schema=False)
    async def readiness(request: Request) -> JSONResponse:
        # Readiness = the server booted, meaning the spec loaded and tools
        # registered — a startup failure never reaches this route.
        return JSONResponse({"status": "ready"})

    @mcp.custom_route("/metrics", methods=["GET"], include_in_schema=False)
    async def metrics_route(request: Request) -> JSONResponse:
        return JSONResponse({"tools": metrics.snapshot()})


async def run(mcp: FastMCP, settings: Settings) -> None:
    """Run the server on the configured transport."""
    if settings.transport == "http":
        logger.info(
            "Starting streamable-HTTP transport on %s:%d%s",
            settings.http_host,
            settings.http_port,
            settings.http_path,
        )
        if not settings.require_inbound_auth:
            logger.warning(
                "HTTP transport has no inbound authentication — development only",
                extra={"event": "insecure_config", "control": "inbound_auth"},
            )
        app = build_http_app(mcp, settings)
        server = uvicorn.Server(
            uvicorn.Config(
                app,
                host=settings.http_host,
                port=settings.http_port,
                log_level=settings.log_level.lower(),
            )
        )
        await server.serve()
    else:
        logger.info("Starting STDIO transport")
        await mcp.run_async(transport="stdio")


def build_http_app(mcp: FastMCP, settings: Settings) -> Any:
    """ASGI app for the streamable-HTTP transport (used by tests/uvicorn).

    The inbound-auth gate wraps the app only when required — STDIO callers
    never reach this path.
    """
    app: Any = mcp.http_app(path=settings.http_path)
    if settings.require_inbound_auth and settings.inbound_token is not None:
        app = InboundAuthMiddleware(
            app,
            token=settings.inbound_token,
            metrics_public=settings.metrics_public,
        )
    return app
