"""Dynamic FastMCP tool generation and registration (Story 6.5).

Every normalized operation becomes one MCP tool. Handlers are generated — no
endpoint-specific hand-written tool functions exist. Each handler:

1. validates caller arguments through the operation's Pydantic model,
2. enforces the authorization policy (confirmation token for gated ops),
3. renders the upstream request from the normalized model,
4. injects upstream credentials via the auth registry,
5. executes through the shared async executor,
6. maps every failure to a sanitized MCP error via the error taxonomy.

Tool signatures are attached via ``__signature__`` so FastMCP advertises the
real per-argument schema to MCP clients.
"""

from __future__ import annotations

import inspect
import logging
from typing import Any, get_type_hints

from fastmcp import FastMCP
from fastmcp.exceptions import ToolError
from fastmcp.tools import Tool
from pydantic import ValidationError

from mcp_server.execution.client import RestExecutor
from mcp_server.execution.request import PreparedRequest, build_request
from mcp_server.generation.arguments import ArgumentSpec, build_argument_spec
from mcp_server.observability.errors import (
    AuthorizationDenied,
    McpServerError,
    to_client_error,
)
from mcp_server.observability.logging import new_correlation_id
from mcp_server.observability.metrics import MetricsRegistry, timed_call
from mcp_server.parsing.guards import SchemaGuards
from mcp_server.parsing.model import Operation, ParsedApi
from mcp_server.security.auth import AuthRegistry
from mcp_server.security.policy import Authorizer, Decision

logger = logging.getLogger(__name__)


def _scrub_errors(exc: ValidationError) -> list[dict[str, Any]]:
    """Pydantic errors minus caller-supplied values (never echoed to clients)."""
    return [
        {k: e[k] for k in ("type", "loc", "msg") if k in e}
        for e in exc.errors(include_url=False)
    ]


def _describe(operation: Operation, spec: ArgumentSpec, authorizer: Authorizer) -> str:
    """Human/agent-facing tool description with arg + security detail."""
    lines: list[str] = []
    if operation.summary:
        lines.append(operation.summary)
    if operation.description and operation.description != operation.summary:
        lines.append(operation.description)
    lines.append(f"{operation.method} {operation.path}")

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
    if required:
        lines.append(f"Required arguments: {', '.join(required)}")
    if optional:
        lines.append(f"Optional arguments: {', '.join(optional)}")

    if operation.security:
        schemes = {
            name for req in operation.security for name in req.schemes
        }
        if schemes:
            lines.append(f"Upstream security: {', '.join(sorted(schemes))}")

    decision = authorizer.evaluate(operation).decision
    if decision is Decision.REQUIRE_CONFIRMATION:
        lines.append(
            "Sensitive operation: requires confirmation_token argument."
        )
    return "\n".join(lines)


def _make_signature(spec: ArgumentSpec) -> inspect.Signature:
    """Build a keyword-only signature mirroring the model's fields."""
    hints = get_type_hints(spec.model, include_extras=True)
    params = []
    for field_name, field_info in spec.model.model_fields.items():
        annotation = hints.get(field_name, field_info.annotation or Any)
        default = (
            inspect.Parameter.empty
            if field_info.is_required()
            else field_info.default
        )
        params.append(
            inspect.Parameter(
                field_name,
                kind=inspect.Parameter.KEYWORD_ONLY,
                default=default,
                annotation=annotation,
            )
        )
    return inspect.Signature(parameters=params)


def _format_result(status: int, body: Any) -> str:
    import json

    try:
        rendered = json.dumps(body, default=str)
    except (TypeError, ValueError):
        rendered = str(body)
    return f"HTTP {status}\n{rendered}"


class ToolFactory:
    """Registers generated tools for every parsed operation."""

    def __init__(
        self,
        mcp: FastMCP,
        api: ParsedApi,
        executor: RestExecutor,
        auth: AuthRegistry,
        authorizer: Authorizer,
        metrics: MetricsRegistry,
        *,
        max_body_bytes: int = 8 * 1024 * 1024,
        guards: SchemaGuards | None = None,
    ) -> None:
        self._mcp = mcp
        self._api = api
        self._executor = executor
        self._auth = auth
        self._authorizer = authorizer
        self._metrics = metrics
        self._max_body_bytes = max_body_bytes
        self._guards = guards
        self.argument_specs: dict[str, ArgumentSpec] = {}

    def _build_handler(
        self, operation: Operation, spec: ArgumentSpec
    ) -> Any:
        async def handler(**kwargs: Any) -> str:
            new_correlation_id()
            with timed_call(self._metrics, operation.name) as timer:
                try:
                    confirmation = kwargs.pop("confirmation_token", None)
                    try:
                        args = spec.model(**kwargs)
                    except ValidationError as exc:
                        raise ToolError(
                            f"validation_error: {_scrub_errors(exc)}"
                        ) from exc
                    self._authorizer.enforce(operation, confirmation)
                    values = args.model_dump(mode="json", by_alias=False)
                    request: PreparedRequest = build_request(
                        operation,
                        values,
                        spec.wire_names,
                        spec.locations,
                        max_body_bytes=self._max_body_bytes,
                    )
                    prepared = {
                        "headers": request.headers,
                        "params": request.params,
                        "cookies": request.cookies,
                    }
                    await self._auth.prepare(operation, prepared)
                    status, body = await self._executor.execute(operation, request)
                except McpServerError as exc:
                    logger.warning(
                        "tool call failed",
                        extra={"tool": operation.name, "method": operation.method, "path": operation.path},
                    )
                    raise ToolError(exc.client_message()) from exc
                except ToolError:
                    raise
                except Exception as exc:  # catch-all → generic surface
                    logger.exception("unexpected tool failure", extra={"tool": operation.name})
                    raise ToolError(to_client_error(exc)) from exc
                timer.success()
                logger.info(
                    "tool call succeeded",
                    extra={"tool": operation.name, "method": operation.method, "path": operation.path, "status": status},
                )
                return _format_result(status, body)

        handler.__name__ = operation.name
        handler.__doc__ = operation.summary or f"{operation.method} {operation.path}"
        signature = _make_signature(spec)
        handler.__signature__ = signature  # type: ignore[attr-defined]
        # pydantic resolves annotations from __annotations__, not __signature__
        handler.__annotations__ = {
            p.name: p.annotation
            for p in signature.parameters.values()
            if p.annotation is not inspect.Parameter.empty
        }
        handler.__annotations__["return"] = str
        return handler

    def register_all(self) -> list[str]:
        """Register one tool per operation; return the registered names."""
        names: list[str] = []
        for operation in self._api.operations:
            gated = (
                operation.requires_confirmation
                or self._authorizer.evaluate(operation).decision
                is Decision.REQUIRE_CONFIRMATION
            )
            spec = build_argument_spec(
                operation, gated=gated, guards=self._guards
            )
            handler = self._build_handler(operation, spec)
            description = _describe(operation, spec, self._authorizer)
            self._mcp.add_tool(
                type(self._mcp).__mro__ and __import__("fastmcp.tools", fromlist=["Tool"]).Tool.from_function(
                    handler, name=operation.name, description=description
                )
            )
            self.argument_specs[operation.name] = spec
            names.append(operation.name)
        logger.info("Registered %d generated tools", len(names))
        return names
