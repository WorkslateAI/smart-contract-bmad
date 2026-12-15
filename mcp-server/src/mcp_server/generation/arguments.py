"""Dynamic Pydantic argument models for generated tools (Story 6.4).

Each operation's parameters + request body produce one ``create_model``-built
model. Constraints survive: ``required``, ``enum``, ``pattern``, ``min/max``,
``minLength``/``maxLength``, ``minItems``/``maxItems``, nested objects, and
composition. Field names colliding with Python keywords or invalid identifiers
are deterministically aliased while the wire name is preserved.

Composition fallback (documented): ``allOf`` of all-object schemas is merged;
``oneOf``/``anyOf`` become smart ``Union`` types (first-match). Circular
``$ref`` references map to free-form ``dict`` via the resolver's
``x-circular-ref`` marker. ``number`` maps to ``Decimal`` — never coerced
through float.
"""

from __future__ import annotations

import keyword
import re
from dataclasses import dataclass
from decimal import Decimal
from typing import Annotated, Any, Literal, Union

from pydantic import BaseModel, ConfigDict, Field, StringConstraints, create_model

from mcp_server.observability.errors import SpecLoadError
from mcp_server.parsing.guards import SchemaGuards
from mcp_server.parsing.model import Operation
from mcp_server.parsing.resolver import CIRCULAR_MARKER

_IDENT_SAFE = re.compile(r"[^a-zA-Z0-9_]")
_MAX_MODEL_DEPTH = 64
_FORMATS_STRING = {
    "date-time", "date", "time", "duration", "uuid", "email", "uri",
    "hostname", "ipv4", "ipv6", "byte", "password", "binary",
}


def _safe_field_name(name: str, used: set[str]) -> str:
    """Deterministic python-safe field name preserving the wire name via alias."""
    candidate = _IDENT_SAFE.sub("_", name)
    if not candidate or candidate[0].isdigit():
        candidate = f"f_{candidate}"
    if keyword.iskeyword(candidate):
        candidate = f"{candidate}_"
    base = candidate
    index = 2
    while candidate in used:
        candidate = f"{base}_{index}"
        index += 1
    used.add(candidate)
    return candidate


def _allof_merge(schemas: list[dict[str, Any]]) -> dict[str, Any] | None:
    """Merge all-object allOf parts; return None if any part is non-object."""
    merged: dict[str, Any] = {"type": "object", "properties": {}, "required": []}
    for part in schemas:
        if part.get("type") != "object" and "properties" not in part:
            return None
        merged["properties"].update(part.get("properties") or {})
        merged["required"] = sorted(
            set(merged["required"]) | set(part.get("required") or [])
        )
    return merged


def _schema_to_annotation(
    schema: dict[str, Any], name_hint: str, _depth: int = 0
) -> Any:
    """Map a resolved JSON Schema node to a Python/Pydantic annotation."""
    if _depth > _MAX_MODEL_DEPTH:
        raise SpecLoadError("A schema exceeds the model-generation depth ceiling.")
    if CIRCULAR_MARKER in schema:
        return dict[str, Any]

    for combiner in ("oneOf", "anyOf"):
        if combiner in schema and isinstance(schema[combiner], list):
            options = [
                _schema_to_annotation(sub, name_hint, _depth + 1)
                for sub in schema[combiner]
            ]
            # Dynamic union from a runtime tuple — the `X | Y` syntax cannot
            # express tuple expansion, so typing.Union is required here.
            return Union[tuple(options)] if options else Any  # noqa: UP007

    if "allOf" in schema and isinstance(schema["allOf"], list):
        merged = _allof_merge(schema["allOf"])
        if merged is not None:
            schema = {**merged, **{k: v for k, v in schema.items() if k != "allOf"}}
        else:
            options = [
                _schema_to_annotation(sub, name_hint, _depth + 1)
                for sub in schema["allOf"]
            ]
            return Union[tuple(options)] if options else Any  # noqa: UP007 — runtime tuple union, pipe syntax impossible

    if "enum" in schema and isinstance(schema["enum"], list) and schema["enum"]:
        values = tuple(schema["enum"])
        annotation = Literal[values]  # type: ignore[valid-type]
        if schema.get("nullable") and None not in values:
            return annotation | None
        return annotation

    schema_type = schema.get("type")
    if isinstance(schema_type, list):  # e.g. ["string", "null"]
        non_null = [t for t in schema_type if t != "null"]
        inner = _schema_to_annotation(
            {**schema, "type": non_null[0] if non_null else "string"},
            name_hint,
            _depth + 1,
        )
        return inner | None

    if schema_type == "string" or schema_type is None:
        fmt = schema.get("format")
        base: Any = str
        if fmt == "binary":
            base = bytes
        constraints: dict[str, Any] = {}
        if "pattern" in schema:
            constraints["pattern"] = schema["pattern"]
        if "minLength" in schema:
            constraints["min_length"] = schema["minLength"]
        if "maxLength" in schema:
            constraints["max_length"] = schema["maxLength"]
        if constraints and base is str:
            return Annotated[str, StringConstraints(**constraints)]
        return base

    if schema_type == "integer":
        meta: dict[str, Any] = {}
        if "minimum" in schema:
            meta["ge"] = schema["minimum"]
        if "maximum" in schema:
            meta["le"] = schema["maximum"]
        return Annotated[int, Field(**meta)] if meta else int

    if schema_type == "number":
        # Decimal preserves exact amounts — no float coercion.
        meta = {}
        if "minimum" in schema:
            meta["ge"] = schema["minimum"]
        if "maximum" in schema:
            meta["le"] = schema["maximum"]
        return Annotated[Decimal, Field(**meta)] if meta else Decimal

    if schema_type == "boolean":
        return bool

    if schema_type == "array":
        item_schema = schema.get("items") or {}
        item_type = _schema_to_annotation(item_schema, f"{name_hint}_item", _depth + 1)
        meta = {}
        if "minItems" in schema:
            meta["min_length"] = schema["minItems"]
        if "maxItems" in schema:
            meta["max_length"] = schema["maxItems"]
        return (
            Annotated[list[item_type], Field(**meta)] if meta else list[item_type]  # type: ignore[valid-type]
        )

    if schema_type == "object" or "properties" in schema:
        return _build_object_model(schema, name_hint, _depth + 1)

    return Any


def _build_object_model(
    schema: dict[str, Any], name_hint: str, _depth: int = 0
) -> Any:
    """Create a nested Pydantic model for an inline object schema."""
    properties = schema.get("properties") or {}
    required = set(schema.get("required") or [])
    if not properties:
        meta: dict[str, Any] = {}
        if "minProperties" in schema:
            meta["min_length"] = schema["minProperties"]
        if "maxProperties" in schema:
            meta["max_length"] = schema["maxProperties"]
        return Annotated[dict[str, Any], Field(**meta)] if meta else dict[str, Any]

    used: set[str] = set()
    fields: dict[str, Any] = {}
    for prop_name, prop_schema in properties.items():
        field_name = _safe_field_name(str(prop_name), used)
        annotation = _schema_to_annotation(
            prop_schema if isinstance(prop_schema, dict) else {},
            f"{name_hint}_{field_name}",
            _depth + 1,
        )
        kwargs: dict[str, Any] = {"alias": str(prop_name)}
        if isinstance(prop_schema, dict) and prop_schema.get("description"):
            kwargs["description"] = prop_schema["description"]
        if prop_name in required:
            fields[field_name] = (annotation, Field(**kwargs))
        else:
            fields[field_name] = (
                annotation | None,
                Field(default=None, **kwargs),
            )
    return create_model(
        f"{name_hint}_model",
        __config__=ConfigDict(populate_by_name=True),
        **fields,
    )


@dataclass(frozen=True)
class ArgumentSpec:
    """The generated model plus its field → wire mapping."""

    model: type[BaseModel]
    wire_names: dict[str, str]  # python field → wire name
    locations: dict[str, str]  # python field → path|query|header|cookie|body|raw_body
    confirmation_gated: bool


def build_argument_spec(
    operation: Operation, *, gated: bool, guards: SchemaGuards | None = None
) -> ArgumentSpec:
    """Build the dynamic argument model for one normalized operation.

    Defensive pass: schemas are re-vetted even though the parser already
    vetted them — ``Operation`` objects may be constructed programmatically.
    """
    active = guards or SchemaGuards()
    for param in operation.parameters:
        active.vet_schema(param.schema_)
    if operation.request_body is not None:
        for body_schema in operation.request_body.media_types.values():
            active.vet_schema(body_schema)
    used: set[str] = set()
    fields: dict[str, Any] = {}
    wire_names: dict[str, str] = {}
    locations: dict[str, str] = {}

    def add(
        wire_name: str,
        location: str,
        schema: dict[str, Any],
        required: bool,
        description: str = "",
    ) -> None:
        # Body properties that collide with a parameter name get a body_ prefix
        # so every argument has a unique python field name.
        preferred = wire_name
        if location == "body" and (wire_name in used or wire_name in _param_wire_names):
            preferred = f"body_{wire_name}"
        field_name = _safe_field_name(preferred, used)
        annotation = _schema_to_annotation(schema, f"{operation.name}_{field_name}")
        kwargs: dict[str, Any] = {}
        if description:
            kwargs["description"] = description
        if required:
            fields[field_name] = (annotation, Field(**kwargs))
        else:
            fields[field_name] = (
                annotation | None,
                Field(default=None, **kwargs),
            )
        wire_names[field_name] = wire_name
        locations[field_name] = location

    _param_wire_names: set[str] = {p.name for p in operation.parameters}

    # Parameters first (path → required), then body properties.
    param_order = {"path": 0, "query": 1, "header": 2, "cookie": 3}
    for param in sorted(
        operation.parameters, key=lambda p: param_order.get(p.location, 4)
    ):
        add(param.name, param.location, param.schema_, param.required, param.description)

    if operation.request_body is not None:
        body = operation.request_body
        schema = body.media_types.get("application/json") or next(
            iter(body.media_types.values()), {}
        )
        properties = schema.get("properties") if isinstance(schema, dict) else None
        if properties:
            required_fields = set(schema.get("required") or [])
            for prop_name, prop_schema in properties.items():
                add(
                    str(prop_name),
                    "body",
                    prop_schema if isinstance(prop_schema, dict) else {},
                    str(prop_name) in required_fields,
                    str(prop_schema.get("description") or "")
                    if isinstance(prop_schema, dict)
                    else "",
                )
        else:
            # Non-object or free-form body: single raw argument.
            add(
                "body",
                "raw_body",
                schema if isinstance(schema, dict) else {},
                body.required,
                body.description or "Request body",
            )

    if gated:
        # Optional in the schema — the authorizer produces the typed denial so
        # the decision is logged/auditable rather than rejected as bad input.
        fields["confirmation_token"] = (
            str | None,
            Field(
                default=None,
                description="Authorization token required for this sensitive operation",
            ),
        )
        used.add("confirmation_token")

    model = create_model(
        f"{operation.name}_arguments",
        __config__=ConfigDict(populate_by_name=True),
        **fields,
    )
    return ArgumentSpec(
        model=model,
        wire_names=wire_names,
        locations=locations,
        confirmation_gated=gated,
    )
