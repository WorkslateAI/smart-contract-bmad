"""Story 6.4 — dynamic Pydantic argument models."""

from __future__ import annotations

from decimal import Decimal
from typing import get_origin

import pytest
from pydantic import ValidationError

from mcp_server.generation.arguments import build_argument_spec
from mcp_server.parsing.model import (
    Operation,
    Parameter,
    RequestBody,
)


def _op(**overrides) -> Operation:
    base = {
        "name": "op",
        "method": "GET",
        "path": "/x",
    }
    base.update(overrides)
    return Operation(**base)


def test_required_and_optional_fields():
    op = _op(
        parameters=(
            Parameter(name="id", location="path", required=True, schema={"type": "string"}),
            Parameter(name="q", location="query", required=False, schema={"type": "integer"}),
        )
    )
    spec = build_argument_spec(op, gated=False)
    model = spec.model(id="a")
    assert model.id == "a"
    assert model.q is None
    with pytest.raises(ValidationError):
        spec.model(q=1)  # missing required 'id'


def test_enum_constraint_enforced():
    op = _op(
        parameters=(
            Parameter(
                name="status",
                location="query",
                required=True,
                schema={"type": "string", "enum": ["open", "closed"]},
            ),
        )
    )
    spec = build_argument_spec(op, gated=False)
    assert spec.model(status="open").status == "open"
    with pytest.raises(ValidationError):
        spec.model(status="bogus")


def test_pattern_and_minmax_constraints():
    op = _op(
        parameters=(
            Parameter(
                name="code",
                location="query",
                required=True,
                schema={"type": "string", "pattern": "^[A-Z]{3}$"},
            ),
            Parameter(
                name="limit",
                location="query",
                required=False,
                schema={"type": "integer", "minimum": 1, "maximum": 10},
            ),
        )
    )
    spec = build_argument_spec(op, gated=False)
    assert spec.model(code="USD").code == "USD"
    with pytest.raises(ValidationError):
        spec.model(code="usd")
    with pytest.raises(ValidationError):
        spec.model(code="USD", limit=99)


def test_nested_object_body_validation():
    op = _op(
        request_body=RequestBody(
            required=True,
            media_types={
                "application/json": {
                    "type": "object",
                    "required": ["addr"],
                    "properties": {
                        "addr": {
                            "type": "object",
                            "required": ["city"],
                            "properties": {"city": {"type": "string"}},
                        }
                    },
                }
            },
        )
    )
    spec = build_argument_spec(op, gated=False)
    ok = spec.model(addr={"city": "X"})
    assert ok.addr.city == "X"
    with pytest.raises(ValidationError):
        spec.model(addr={"nocity": True})


def test_keyword_collision_aliased():
    op = _op(
        parameters=(
            Parameter(name="in", location="query", required=True, schema={"type": "string"}),
            Parameter(name="class", location="query", required=False, schema={"type": "string"}),
        )
    )
    spec = build_argument_spec(op, gated=False)
    model = spec.model(in_="v")
    assert model.in_ == "v"
    # wire name preserved
    assert spec.wire_names["in_"] == "in"
    assert spec.wire_names["class_"] == "class"


def test_number_is_decimal_not_float():
    op = _op(
        request_body=RequestBody(
            required=True,
            media_types={
                "application/json": {
                    "type": "object",
                    "required": ["amount"],
                    "properties": {"amount": {"type": "number"}},
                }
            },
        )
    )
    spec = build_argument_spec(op, gated=False)
    model = spec.model(amount="19.99")
    assert isinstance(model.amount, Decimal)
    dumped = model.model_dump(mode="json")
    assert dumped["amount"] == 19.99 or dumped["amount"] == "19.99"


def test_body_param_collision_prefixed():
    op = _op(
        parameters=(
            Parameter(name="id", location="path", required=True, schema={"type": "string"}),
        ),
        request_body=RequestBody(
            required=True,
            media_types={
                "application/json": {
                    "type": "object",
                    "properties": {"id": {"type": "integer"}},
                }
            },
        )
    )
    spec = build_argument_spec(op, gated=False)
    assert spec.locations["id"] == "path"
    assert spec.locations["body_id"] == "body"


def test_confirmation_gated_adds_token():
    op = _op(method="DELETE")
    spec = build_argument_spec(op, gated=True)
    assert "confirmation_token" in spec.model.model_fields
    assert spec.confirmation_gated


def test_circular_schema_maps_to_dict(parsed_api):
    # Customer.referrer is circular → field accepts a free-form dict.
    op = _op(
        request_body=RequestBody(
            required=True,
            media_types={
                "application/json": {
                    "type": "object",
                    "properties": {
                        "node": {
                            "type": "object",
                            "properties": {
                                "loop": {"x-circular-ref": "#/x"},
                            },
                        }
                    },
                }
            },
        )
    )
    spec = build_argument_spec(op, gated=False)
    model = spec.model(node={"loop": {"anything": 1}})
    assert model.node.loop == {"anything": 1}
