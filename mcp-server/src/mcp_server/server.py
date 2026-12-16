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
from mcp_server.observability.errors import ConfigurationError, SpecLoadError
from mcp_server.observability.metrics import MetricsRegistry
from mcp_server.parsing.guards import SchemaGuards
from mcp_server.parsing.loader import SpecFetchPolicy, load_validated_spec
from mcp_server.parsing.model import ParsedApi
from mcp_server.parsing.parser import SpecParser
from mcp_server.security.auth import AuthRegistry
from mcp_server.security.policy import Authorizer, Decision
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
    fetch_policy = SpecFetchPolicy(
        allowed_hosts=settings.spec_allowed_host_set,
        block_private_ips=settings.spec_block_private_ips,
        allow_insecure_http=settings.spec_allow_insecure_http,
        max_bytes=settings.spec_max_bytes,
        sha256=settings.spec_sha256,
        max_redirects=settings.spec_max_redirects,
    )
    document = await load_validated_spec(
        settings.spec_source,
        timeout=settings.spec_fetch_timeout,
        policy=fetch_policy,
        # Same trust/mTLS configuration as runtime upstream calls: endpoints
        # requiring client-auth or serving private-CA certificates otherwise
        # fail the spec fetch during the TLS handshake.
        ssl_context=settings.upstream_ssl_context(),
    )
    guards = SchemaGuards(
        max_enum_values=settings.spec_max_enum_values,
        max_string_length=settings.spec_max_string_length,
        max_items=settings.spec_max_items,
        max_properties=settings.spec_max_properties,
        max_depth=settings.spec_max_doc_depth,
    )
    api = SpecParser(
        max_ref_depth=settings.spec_max_ref_depth,
        max_resolved_nodes=settings.spec_max_resolved_nodes,
        max_doc_depth=settings.spec_max_doc_depth,
        max_operations=settings.spec_max_operations,
        guards=guards,
    ).parse(document)
    if not api.operations:
        raise SpecLoadError("Spec contains no operations to expose.")

    executor = RestExecutor(settings)
    metrics = MetricsRegistry()
    auth = AuthRegistry(
        api,
        bearer_passthrough=settings.bearer_passthrough,
        http_client=executor.http_client,
        allowed_token_hosts=settings.oauth2_allowed_token_host_set,
    )
    authorizer = Authorizer(settings.authz_policy, settings.confirmation_token)
    gated = any(
        authorizer.evaluate(op).decision is Decision.REQUIRE_CONFIRMATION
        for op in api.operations
    )
    if gated and settings.confirmation_token is None:
        raise ConfigurationError(
            "Operations requiring confirmation exist but "
            "MCP_CONFIRMATION_TOKEN is not configured."
        )

    mcp = FastMCP(name=f"{api.title} MCP")
    factory = ToolFactory(
        mcp,
        api,
        executor,
        auth,
        authorizer,
        metrics,
        max_body_bytes=settings.max_request_bytes,
        guards=guards,
    )
    tool_names = factory.register_all()

    operations_by_name = {op.name: op for op in api.operations}
    catalog = build_tool_catalog(factory.argument_specs, operations_by_name)
    register_resources(
        mcp,
        sanitized_spec=sanitize_spec(
            api.raw_spec, strip_external=settings.sanitize_external_urls
        ),
        tool_catalog=catalog,
    )
    register_prompts(
        mcp,
        [operations_by_name[name] for name in tool_names],
        factory.argument_specs,
    )
    # Epic 10 — mount the five-stage reconciliation tools into the same server
    # so one process exposes the OpenAPI-generated tools and all reconciliation
    # tools together. Mounted without a namespace: reconciliation tool names
    # (ingest_file, reconcile_datasets, ...) are fixed and collision-checked
    # against the generated OpenAPI tool names.
    from recon_server.server import mcp as recon_mcp

    recon_tool_names = {
        "ingest_file", "standardize_dataset", "load_chart_of_accounts", "categorize_dataset",
        "reconcile_datasets", "generate_report", "generate_insights", "get_review_queue",
        "approve_journal_entry", "reject_journal_entry", "export_approved_entries",
        "get_audit_trail", "health",
    }
    collisions = recon_tool_names & set(tool_names)
    if collisions:
        raise ConfigurationError(
            f"Tool name collision between OpenAPI operations and reconciliation tools: {sorted(collisions)}"
        )
    mcp.mount(recon_mcp)
    logger.info(
        "reconciliation tools mounted",
        extra={"event": "recon_mounted", "tool_count": len(recon_tool_names)},
    )

    if settings.transport == "http":
        add_health_routes(mcp, metrics)

    return BuiltServer(mcp=mcp, api=api, executor=executor, metrics=metrics)
