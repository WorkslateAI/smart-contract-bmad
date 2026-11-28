"""MCP resources exposing the spec and tool catalog (Story 6.10).

Published URIs (recorded in README):
- ``openapi://spec`` — the ingested document with security-sensitive fields
  stripped (``securitySchemes`` replaced by type/name summaries; ``servers``
  removed so internal URLs never reach the client).
- ``openapi://tools`` — the generated tool catalog (name, method, path,
  required/optional arguments, security scheme names, gating).

Both derive from the normalized model at startup — a spec change updates them
without code changes.
"""

from __future__ import annotations

import json
import logging
from typing import Any

from fastmcp import FastMCP

from mcp_server.generation.arguments import ArgumentSpec

logger = logging.getLogger(__name__)


def _strip_external_urls(node: Any) -> None:
    """Remove ``externalDocs`` blocks and info contact/license URLs (iterative)."""
    stack: list[Any] = [node]
    while stack:
        current = stack.pop()
        if isinstance(current, dict):
            current.pop("externalDocs", None)
            stack.extend(current.values())
        elif isinstance(current, list):
            stack.extend(current)


def sanitize_spec(
    raw: dict[str, Any], *, strip_external: bool = False
) -> dict[str, Any]:
    """Strip deployment-sensitive fields from the raw spec for exposure."""
    sanitized = json.loads(json.dumps(raw, default=str))
    sanitized.pop("servers", None)
    if strip_external:
        info = sanitized.get("info")
        if isinstance(info, dict):
            for key in ("contact", "license"):
                sub = info.get(key)
                if isinstance(sub, dict):
                    sub.pop("url", None)
        _strip_external_urls(sanitized)
    components = sanitized.get("components")
    if isinstance(components, dict) and "securitySchemes" in components:
        components["securitySchemes"] = {
            name: {
                "type": scheme.get("type"),
                "in": scheme.get("in"),
                "scheme": scheme.get("scheme"),
                "name": scheme.get("name") if scheme.get("type") == "apiKey" else None,
            }
            for name, scheme in components["securitySchemes"].items()
            if isinstance(scheme, dict)
        }
    return sanitized


def build_tool_catalog(
    argument_specs: dict[str, ArgumentSpec],
    operations: dict[str, Any],
) -> list[dict[str, Any]]:
    """Serializable catalog: tool name → method/path/args/security."""
    catalog: list[dict[str, Any]] = []
    for name, spec in argument_specs.items():
        operation = operations[name]
        required = [
            spec.wire_names[f]
            for f, info in spec.model.model_fields.items()
            if info.is_required() and f in spec.wire_names
        ]
        optional = [
            spec.wire_names[f]
            for f, info in spec.model.model_fields.items()
            if not info.is_required() and f in spec.wire_names
        ]
        catalog.append(
            {
                "tool": name,
                "method": operation.method,
                "path": operation.path,
                "summary": operation.summary,
                "tags": list(operation.tags),
                "required_arguments": required,
                "optional_arguments": optional,
                "security_schemes": sorted(
                    {s for req in operation.security for s in req.schemes}
                ),
                "requires_confirmation": spec.confirmation_gated,
            }
        )
    return catalog


def register_resources(
    mcp: FastMCP,
    *,
    sanitized_spec: dict[str, Any],
    tool_catalog: list[dict[str, Any]],
) -> None:
    """Register the two static-at-startup resources on the server."""

    @mcp.resource("openapi://spec", name="openapi_spec", mime_type="application/json")
    def openapi_spec() -> str:  # noqa: D401 - FastMCP resource
        return json.dumps(sanitized_spec, indent=2, default=str)

    @mcp.resource("openapi://tools", name="tool_catalog", mime_type="application/json")
    def tool_catalog_resource() -> str:
        return json.dumps(tool_catalog, indent=2, default=str)
