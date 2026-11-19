"""Transport selection and health endpoints (Stories 6.11, 6.12).

The same generated server serves either transport — selected purely by
``MCP_TRANSPORT``. HTTP mode also publishes ``/health/live``,
``/health/ready``, and ``/metrics`` routes for the compose healthcheck.
"""

from __future__ import annotations

import logging
from typing import Any

from fastmcp import FastMCP
from starlette.requests import Request
from starlette.responses import JSONResponse

from mcp_server.config.settings import Settings
from mcp_server.observability.metrics import MetricsRegistry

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
        await mcp.run_async(
            transport="http",
            host=settings.http_host,
            port=settings.http_port,
            path=settings.http_path,
        )
    else:
        logger.info("Starting STDIO transport")
        await mcp.run_async(transport="stdio")


def build_http_app(mcp: FastMCP, settings: Settings) -> Any:
    """ASGI app for the streamable-HTTP transport (used by tests/uvicorn)."""
    return mcp.http_app(path=settings.http_path)
