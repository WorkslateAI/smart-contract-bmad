"""Request rendering from the normalized operation model (Story 6.6).

Builds the wire request purely from :class:`Operation` — path-template
substitution, query/header/cookie serialization, and body encoding for
``application/json`` plus ``application/x-www-form-urlencoded`` and
``multipart/form-data``. No endpoint-specific logic exists here.
"""

from __future__ import annotations

import json
import re
from dataclasses import dataclass, field
from decimal import Decimal
from typing import Any
from urllib.parse import quote

from mcp_server.observability.errors import ToolValidationError
from mcp_server.parsing.model import Operation

_PATH_PARAM = re.compile(r"\{([^}]+)\}")

_JSON_MEDIA = "application/json"
_FORM_MEDIA = "application/x-www-form-urlencoded"
_MULTIPART_MEDIA = "multipart/form-data"
_DEFAULT_MAX_BODY_BYTES = 8 * 1024 * 1024


@dataclass
class PreparedRequest:
    """Everything the executor needs to send one upstream call."""

    method: str
    path: str
    params: list[tuple[str, str]] = field(default_factory=list)
    headers: dict[str, str] = field(default_factory=dict)
    cookies: dict[str, str] = field(default_factory=dict)
    json_body: Any = None
    form_body: dict[str, Any] | None = None
    has_body: bool = False


def _serialize_value(value: Any) -> str:
    """Type-faithful scalar serialization for path/query/header/cookie."""
    if isinstance(value, bool):
        return "true" if value else "false"
    if isinstance(value, Decimal):
        return format(value, "f")  # never coerced through float
    return str(value)


def _serialized_header_value(value: Any, location: str) -> str:
    """Serialize a header/cookie value; CR/LF smuggling is rejected outright."""
    serialized = _serialize_value(value)
    if "\r" in serialized or "\n" in serialized:
        raise ToolValidationError(
            f"A {location} argument contains a CR/LF character."
        )
    return serialized


def _body_size(request: PreparedRequest) -> int:
    """Best-effort serialized size of the request body in bytes."""
    if request.json_body is not None:
        try:
            return len(json.dumps(request.json_body, default=str).encode("utf-8"))
        except (TypeError, ValueError):
            return len(str(request.json_body).encode("utf-8"))
    if request.form_body is not None:
        total = 0
        for key, value in request.form_body.items():
            total += len(str(key)) + len(_serialize_value(value))
        return total
    return 0


def _explode_query(params: list[tuple[str, str]], name: str, value: Any) -> None:
    """Serialize a query parameter (form style, exploded for arrays/objects)."""
    if isinstance(value, list):
        for item in value:
            params.append((name, _serialize_value(item)))
    elif isinstance(value, dict):
        for key, item in value.items():
            params.append((name, _serialize_value(key)))
            params.append((name, _serialize_value(item)))
    else:
        params.append((name, _serialize_value(value)))


def build_request(
    operation: Operation,
    arguments: dict[str, Any],
    wire_names: dict[str, str],
    locations: dict[str, str],
    *,
    max_body_bytes: int = _DEFAULT_MAX_BODY_BYTES,
) -> PreparedRequest:
    """Render a :class:`PreparedRequest` from validated tool arguments.

    ``arguments`` maps python field names → values; ``wire_names`` maps them to
    the names sent on the wire; ``locations`` maps them to
    path/query/header/cookie/body.
    """
    request = PreparedRequest(method=operation.method, path=operation.path)

    path_values: dict[str, Any] = {}
    body_fields: dict[str, Any] = {}
    for field_name, value in arguments.items():
        if value is None and field_name not in arguments:
            continue
        wire = wire_names.get(field_name, field_name)
        location = locations.get(field_name)
        if location == "path":
            path_values[wire] = value
        elif location == "query":
            if value is not None:
                _explode_query(request.params, wire, value)
        elif location == "header":
            if value is not None:
                request.headers[wire] = _serialized_header_value(value, "header")
        elif location == "cookie":
            if value is not None:
                request.cookies[wire] = _serialized_header_value(value, "cookie")
        elif location == "body":
            body_fields[wire] = value
        elif location == "raw_body":
            body_fields["__raw__"] = value

    def _replace(match: re.Match[str]) -> str:
        name = match.group(1)
        if name not in path_values:
            raise ToolValidationError(
                f"Missing required path parameter {name!r}."
            )
        return quote(_serialize_value(path_values[name]), safe="")

    request.path = _PATH_PARAM.sub(_replace, operation.path)

    if operation.request_body is not None:
        request.has_body = True
        media_types = operation.request_body.media_types
        if _JSON_MEDIA in media_types or not media_types:
            if "__raw__" in body_fields:
                request.json_body = body_fields["__raw__"]
            else:
                request.json_body = {
                    k: v for k, v in body_fields.items() if v is not None or k in body_fields
                }
            request.headers.setdefault("Content-Type", _JSON_MEDIA)
        elif _FORM_MEDIA in media_types:
            request.form_body = body_fields
            request.headers.setdefault("Content-Type", _FORM_MEDIA)
        elif _MULTIPART_MEDIA in media_types:
            request.form_body = body_fields  # httpx encodes as multipart via data=
            request.headers.setdefault("Content-Type", _MULTIPART_MEDIA)
        else:
            # Unmapped media type: send raw JSON — documented pass-through.
            request.json_body = body_fields.get("__raw__", body_fields)
            request.headers.setdefault("Content-Type", _JSON_MEDIA)
        if _body_size(request) > max_body_bytes:
            raise ToolValidationError(
                "The request body exceeds the configured byte ceiling."
            )
    return request
