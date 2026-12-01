"""Story 6.3 — operation parsing, $ref resolution, normalized model."""

from __future__ import annotations

import copy

import pytest

from mcp_server.observability.errors import SpecLoadError
from mcp_server.parsing.guards import SchemaGuards
from mcp_server.parsing.parser import SpecParser
from mcp_server.parsing.resolver import CIRCULAR_MARKER


def _op(api, name):
    return next(o for o in api.operations if o.name == name)


def test_parses_all_operations(parsed_api):
    names = {o.name for o in parsed_api.operations}
    assert names == {
        "listorders",
        "getorderbyid",
        "deleteorder",
        "createtransfer",
        "get_health",
    }


def test_path_parameter_extracted(parsed_api):
    op = _op(parsed_api, "getorderbyid")
    param = next(p for p in op.parameters if p.name == "orderId")
    assert param.location == "path"
    assert param.required
    assert param.schema_["pattern"] == "^[a-z0-9-]+$"


def test_ref_resolution_nested(parsed_api):
    op = _op(parsed_api, "createtransfer")
    body = op.request_body
    assert body is not None
    schema = body.media_types["application/json"]
    assert "amount" in schema["properties"]  # $ref'd OrderCreate resolved


def test_circular_ref_marked_not_crashing(parsed_api):
    op = _op(parsed_api, "listorders")
    order_schema = op.responses["200"].media_types["application/json"]["items"]
    customer = order_schema["properties"]["customer"]
    # Customer.referrer -> Customer is circular; marked via resolver marker.
    assert customer["properties"]["referrer"] == {
        CIRCULAR_MARKER: "#/components/schemas/Customer"
    }


def test_operation_id_missing_generates_name(sample_spec):
    spec = copy.deepcopy(sample_spec)
    spec["paths"]["/health"]["get"].pop("operationId", None)
    api = SpecParser().parse(spec)
    assert _op(api, "get_health")


def test_spec_level_vs_global_security(parsed_api):
    # /health overrides global apiKey with explicit empty security
    health = _op(parsed_api, "get_health")
    assert not health.security or all(not r.schemes for r in health.security)
    # other ops inherit global apiKey requirement
    orders = _op(parsed_api, "listorders")
    assert any("apiKey" in r.schemes for r in orders.security)


def test_extensions_and_flags(parsed_api):
    delete_op = _op(parsed_api, "deleteorder")
    assert delete_op.irreversible
    assert delete_op.method == "DELETE"


def test_name_collision_deduped(sample_spec):
    spec = copy.deepcopy(sample_spec)
    spec["paths"]["/orders2"] = {
        "get": {"operationId": "listOrders", "responses": {}}
    }
    api = SpecParser().parse(spec)
    names = [o.name for o in api.operations]
    assert "listorders_2" in names


def test_unresolvable_ref_skipped_not_crashing(sample_spec):
    spec = copy.deepcopy(sample_spec)
    spec["paths"]["/bad"] = {
        "get": {
            "operationId": "bad",
            "parameters": [{"$ref": "#/components/parameters/Missing"}],
            "responses": {},
        }
    }
    api = SpecParser().parse(spec)  # must not raise
    assert _op(api, "bad")


@pytest.mark.parametrize(
    "pattern",
    [
        r"^(?:0|[1-9][0-9]{0,35})(?:\.[0-9]{1,18})?$",
        r"^[A-Za-z0-9_.:-]+( [A-Za-z0-9_.:-]+)*$",
    ],
)
def test_pattern_guard_accepts_benign_production_patterns(pattern):
    SchemaGuards().vet_pattern(pattern)


@pytest.mark.parametrize("pattern", [r"(a+)+", r"(x*){2,}"])
def test_pattern_guard_rejects_nested_quantifiers(pattern):
    with pytest.raises(SpecLoadError, match="nested quantifier"):
        SchemaGuards().vet_pattern(pattern)
