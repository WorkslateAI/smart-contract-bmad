"""OpenAPI → normalized model parser (Story 6.3).

Walks ``paths`` once, resolves ``$ref`` references through :class:`RefResolver`, merges
path-level and operation-level parameters, derives deterministic tool names,
and produces :class:`ParsedApi` — the only model consumed downstream.
Constructs the framework cannot map are skipped with a logged warning.
"""

from __future__ import annotations

import logging
import re
from typing import Any

from mcp_server.parsing.guards import SchemaGuards
from mcp_server.parsing.model import (
    Operation,
    Parameter,
    ParsedApi,
    RequestBody,
    ResponseInfo,
    SecurityRequirement,
    SecuritySchemeInfo,
)
from mcp_server.parsing.resolver import RefResolver
from mcp_server.observability.errors import SpecLoadError

logger = logging.getLogger(__name__)

_HTTP_METHODS = ("get", "put", "post", "delete", "options", "head", "patch", "trace")
_PARAM_LOCATIONS = ("path", "query", "header", "cookie")

_NAME_SAFE = re.compile(r"[^a-zA-Z0-9_]+")


def _tool_name(method: str, path: str, operation_id: str | None) -> str:
    """Deterministic tool name: sanitized operationId, else method+path."""
    if operation_id:
        name = _NAME_SAFE.sub("_", operation_id).strip("_").lower()
    else:
        # /orders/{id}/items -> get_orders_id_items
        slug = _NAME_SAFE.sub("_", path).strip("_")
        name = f"{method.lower()}_{slug.lower()}"
    if not name:
        name = f"{method.lower()}_operation"
    if name[0].isdigit():
        name = f"op_{name}"
    return name


def _dedupe(name: str, used: set[str]) -> str:
    """Resolve name collisions deterministically (name, name_2, name_3...)."""
    candidate = name
    index = 2
    while candidate in used:
        candidate = f"{name}_{index}"
        index += 1
    if candidate != name:
        logger.warning("Tool name collision on %r — renamed to %r", name, candidate)
    used.add(candidate)
    return candidate


def _resolve_or_none(resolver: RefResolver, node: Any, context: str) -> Any:
    """Resolve a node; on failure log a warning and return None (skip, don't crash)."""
    try:
        return resolver.resolve(node)
    except SpecLoadError as exc:
        logger.warning("Skipping unresolvable construct at %s: %s", context, exc.detail)
        return None


def _check_doc_depth(node: Any, max_depth: int) -> None:
    """Iterative depth check on the raw document — never recurses."""
    stack: list[tuple[Any, int]] = [(node, 1)]
    while stack:
        current, depth = stack.pop()
        if depth > max_depth:
            raise SpecLoadError("Spec exceeds the document nesting-depth ceiling.")
        if isinstance(current, dict):
            stack.extend((v, depth + 1) for v in current.values())
        elif isinstance(current, list):
            stack.extend((v, depth + 1) for v in current)


def _parse_parameters(
    resolver: RefResolver,
    guards: SchemaGuards,
    op_node: dict[str, Any],
    path_node: dict[str, Any],
    context: str,
) -> tuple[Parameter, ...]:
    """Merge path-level + operation-level parameters (operation wins on name+in)."""
    merged: dict[tuple[str, str], Parameter] = {}
    for param_list in (
        path_node.get("parameters") or [],
        op_node.get("parameters") or [],
    ):
        for source in param_list:
            resolved = _resolve_or_none(resolver, source, f"{context} parameter")
            if not isinstance(resolved, dict):
                continue
            name = resolved.get("name")
            location = resolved.get("in")
            if not isinstance(name, str) or location not in _PARAM_LOCATIONS:
                logger.warning("Skipping parameter with invalid name/in at %s", context)
                continue
            schema = resolved.get("schema") or {}
            if isinstance(schema, dict):
                guards.vet_schema(schema)
            merged[(name, location)] = Parameter(
                name=name,
                location=location,  # type: ignore[arg-type]
                required=bool(resolved.get("required", location == "path")),
                description=str(resolved.get("description") or ""),
                schema=schema if isinstance(schema, dict) else {},
            )
    return tuple(merged.values())


def _parse_request_body(
    resolver: RefResolver,
    guards: SchemaGuards,
    op_node: dict[str, Any],
    context: str,
) -> RequestBody | None:
    raw = op_node.get("requestBody")
    if raw is None:
        return None
    resolved = _resolve_or_none(resolver, raw, f"{context} requestBody")
    if not isinstance(resolved, dict):
        return None
    media_types: dict[str, dict[str, Any]] = {}
    for media_type, media_obj in (resolved.get("content") or {}).items():
        if isinstance(media_obj, dict):
            schema = media_obj.get("schema") or {}
            if isinstance(schema, dict):
                guards.vet_schema(schema)
            media_types[str(media_type)] = schema if isinstance(schema, dict) else {}
    if not media_types:
        return None
    return RequestBody(
        required=bool(resolved.get("required", False)),
        description=str(resolved.get("description") or ""),
        media_types=media_types,
    )


def _parse_responses(
    resolver: RefResolver,
    guards: SchemaGuards,
    op_node: dict[str, Any],
    context: str,
) -> dict[str, ResponseInfo]:
    out: dict[str, ResponseInfo] = {}
    for status, raw in (op_node.get("responses") or {}).items():
        resolved = _resolve_or_none(resolver, raw, f"{context} response {status}")
        if not isinstance(resolved, dict):
            continue
        media_types: dict[str, dict[str, Any]] = {}
        for media_type, media_obj in (resolved.get("content") or {}).items():
            if isinstance(media_obj, dict):
                schema = media_obj.get("schema") or {}
                if isinstance(schema, dict):
                    guards.vet_schema(schema)
                media_types[str(media_type)] = schema if isinstance(schema, dict) else {}
        out[str(status)] = ResponseInfo(
            description=str(resolved.get("description") or ""),
            media_types=media_types,
        )
    return out


def _parse_security(raw: Any) -> tuple[SecurityRequirement, ...]:
    """Normalize a security requirement list; malformed entries are skipped."""
    if not isinstance(raw, list):
        return ()
    requirements: list[SecurityRequirement] = []
    for entry in raw:
        if isinstance(entry, dict):
            schemes = {
                str(name): [str(s) for s in (scopes or [])]
                for name, scopes in entry.items()
                if isinstance(scopes, list) or scopes is None
            }
            requirements.append(SecurityRequirement(schemes=schemes))
    return tuple(requirements)


def _parse_security_schemes(
    resolver: RefResolver, document: dict[str, Any]
) -> dict[str, SecuritySchemeInfo]:
    out: dict[str, SecuritySchemeInfo] = {}
    components = document.get("components") or {}
    for name, raw in (components.get("securitySchemes") or {}).items():
        resolved = _resolve_or_none(resolver, raw, f"securityScheme {name}")
        if not isinstance(resolved, dict):
            continue
        scheme_type = resolved.get("type")
        if scheme_type not in ("apiKey", "http", "oauth2", "openIdConnect"):
            logger.warning(
                "Unsupported security scheme type %r for %s — operations "
                "requiring it will fail fast at call time",
                scheme_type,
                name,
            )
        token_url = ""
        flows = resolved.get("flows") or {}
        if isinstance(flows, dict):
            cc = flows.get("clientCredentials") or {}
            if isinstance(cc, dict):
                token_url = str(cc.get("tokenUrl") or "")
        api_key_in = resolved.get("in")
        out[str(name)] = SecuritySchemeInfo(
            name=str(name),
            type=str(scheme_type or ""),
            api_key_name=str(resolved.get("name") or ""),
            api_key_in=api_key_in if api_key_in in _PARAM_LOCATIONS[:3] else None,
            http_scheme=str(resolved.get("scheme") or ""),
            token_url=token_url,
        )
    return out


class SpecParser:
    """Produces the normalized :class:`ParsedApi` from a validated document.

    Bounded by construction: document depth, ``$ref`` chain/node budgets, and
    operation count are configurable; every schema the spec supplies is vetted
    through :class:`SchemaGuards` before it reaches the normalized model.
    """

    def __init__(
        self,
        *,
        max_ref_depth: int = 32,
        max_resolved_nodes: int = 50_000,
        max_doc_depth: int = 64,
        max_operations: int = 500,
        guards: SchemaGuards | None = None,
    ) -> None:
        self._max_ref_depth = max_ref_depth
        self._max_resolved_nodes = max_resolved_nodes
        self._max_doc_depth = max_doc_depth
        self._max_operations = max_operations
        self._guards = guards or SchemaGuards(max_depth=max_doc_depth)

    def parse(self, document: dict[str, Any]) -> ParsedApi:
        _check_doc_depth(document, self._max_doc_depth)
        resolver = RefResolver(
            document,
            max_depth=self._max_ref_depth,
            max_nodes=self._max_resolved_nodes,
        )
        info = document.get("info") or {}
        global_security = _parse_security(document.get("security"))
        security_schemes = _parse_security_schemes(resolver, document)

        operations: list[Operation] = []
        used_names: set[str] = set()
        paths = document.get("paths") or {}
        if not isinstance(paths, dict):
            raise SpecLoadError("Spec 'paths' is not an object.")

        for path, path_node in paths.items():
            if not isinstance(path_node, dict):
                logger.warning("Skipping non-object path item %r", path)
                continue
            for method, op_node in path_node.items():
                if method.lower() not in _HTTP_METHODS:
                    continue  # parameters/summary/$ref keys on the path item
                context = f"{method.upper()} {path}"
                if not isinstance(op_node, dict):
                    logger.warning("Skipping non-object operation at %s", context)
                    continue
                op_security_raw = op_node.get("security")
                security = (
                    global_security
                    if op_security_raw is None
                    else _parse_security(op_security_raw)
                )
                operation_id = op_node.get("operationId")
                name = _dedupe(
                    _tool_name(
                        method, str(path), operation_id if isinstance(operation_id, str) else None
                    ),
                    used_names,
                )
                extensions = {
                    k: v for k, v in op_node.items() if k.startswith("x-")
                }
                if len(operations) >= self._max_operations:
                    raise SpecLoadError(
                        "Spec exceeds the operation-count ceiling."
                    )
                operations.append(
                    Operation(
                        name=name,
                        method=method.upper(),
                        path=str(path),
                        summary=str(op_node.get("summary") or ""),
                        description=str(op_node.get("description") or ""),
                        tags=tuple(
                            str(t) for t in (op_node.get("tags") or []) if isinstance(t, str)
                        ),
                        parameters=_parse_parameters(
                            resolver, self._guards, op_node, path_node, context
                        ),
                        request_body=_parse_request_body(
                            resolver, self._guards, op_node, context
                        ),
                        responses=_parse_responses(
                            resolver, self._guards, op_node, context
                        ),
                        security=security,
                        idempotent=bool(extensions.get("x-idempotent")),
                        irreversible=bool(extensions.get("x-irreversible")),
                        financial=bool(extensions.get("x-financial")),
                    )
                )

        logger.info("Parsed %d operations from spec", len(operations))
        return ParsedApi(
            title=str(info.get("title") or "API"),
            version=str(info.get("version") or ""),
            operations=tuple(operations),
            security_schemes=security_schemes,
            raw_spec=document,
        )
