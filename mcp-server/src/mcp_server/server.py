"""Composition root — wires every layer into the FastMCP server.

Startup sequence (fail-fast, no partial surface):
1. Load + validate the OpenAPI document (Story 6.2) — aborts on any error.
2. Parse to the normalized model (Story 6.3).
3. Build the shared executor (6.6), auth registry (6.7), authorizer (6.8),
   metrics (6.9).
4. Generate + register tools (6.4/6.5), resources + prompts (6.10).
5. Hand the populated :class:`FastMCP` to the transport layer (6.11).
"""

from __future__ import annotations

import logging
from dataclasses import dataclass

from fastmcp import FastMCP

from mcp_server.config.settings import Settings
from mcp_server.execution.client import RestExecutor
from mcp_server.generation.prompts import register_prompts
from mcp_server.generation.resources import (
    build_tool_catalog,
    register_resources,
    sanitize_spec,
)
from mcp_server.generation.tools import ToolFactory
from mcp_server.observability.errors import SpecLoadError
from mcp_server.observability.metrics import MetricsRegistry
from mcp_server.parsing.loader import load_validated_spec
from mcp_server.parsing.model import ParsedApi
from mcp_server.parsing.parser import SpecParser
from mcp_server.security.auth import AuthRegistry
from mcp_server.security.policy import Authorizer
from mcp_server.transport.runner import add_health_routes

logger = logging.getLogger(__name__)


@dataclass
class BuiltServer:
    """Everything the transport layer and tests need."""

    mcp: FastMCP
    api: ParsedApi
    executor: RestExecutor
    metrics: MetricsRegistry


async def build_server(settings: Settings) -> BuiltServer:
    """Load the spec and produce a fully populated FastMCP server."""
    document = await load_validated_spec(
        settings.spec_source, timeout=settings.spec_fetch_timeout
    )
    api = SpecParser().parse(document)
    if not api.operations:
        raise SpecLoadError("Spec contains no operations to expose.")

    executor = RestExecutor(settings)
    metrics = MetricsRegistry()
    auth = AuthRegistry(
        api,
        bearer_passthrough=settings.bearer_passthrough,
        http_client=executor.http_client,
    )
    authorizer = Authorizer(settings.authz_policy, settings.confirmation_token)

    mcp = FastMCP(name=f"{api.title} MCP")
    factory = ToolFactory(mcp, api, executor, auth, authorizer, metrics)
    tool_names = factory.register_all()

    operations_by_name = {op.name: op for op in api.operations}
    catalog = build_tool_catalog(factory.argument_specs, operations_by_name)
    register_resources(
        mcp, sanitized_spec=sanitize_spec(api.raw_spec), tool_catalog=catalog
    )
    register_prompts(
        mcp,
        [operations_by_name[name] for name in tool_names],
        factory.argument_specs,
    )
    if settings.transport == "http":
        add_health_routes(mcp, metrics)

    return BuiltServer(mcp=mcp, api=api, executor=executor, metrics=metrics)
