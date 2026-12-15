"""Generates the hostile-spec fixture corpus for Story 8.12.

Run once to (re)create the YAML fixtures in this directory; the fixtures are
committed artifacts - this script documents how each hostile shape is built.
"""

from __future__ import annotations

import io
import os

import yaml

BASE = os.path.dirname(__file__)


def dump(name: str, doc: dict) -> None:
    path = os.path.join(BASE, name)
    with io.open(path, "w", encoding="utf-8", newline="\n") as fh:
        yaml.safe_dump(doc, fh, sort_keys=False)
    print(f"wrote {name}")


def base_spec() -> dict:
    return {
        "openapi": "3.0.3",
        "info": {"title": "fixture", "version": "1.0.0"},
        "paths": {},
        "components": {"schemas": {}},
    }


def response_with_schema(schema: dict) -> dict:
    return {
        "200": {
            "description": "ok",
            "content": {"application/json": {"schema": schema}},
        }
    }


def operation(op_id: str, schema: dict | None = None, extra: dict | None = None) -> dict:
    op: dict = {"operationId": op_id, "responses": response_with_schema(schema or {"type": "object"})}
    if extra:
        op.update(extra)
    return {"get": op}


# valid baseline
doc = base_spec()
doc["paths"] = {"/ping": operation("ping")}
dump("valid-baseline.yaml", doc)

# deep $ref chain: 200 linked schemas
doc = base_spec()
depth = 200
schemas = {}
for i in range(depth):
    if i + 1 < depth:
        schemas[f"Chain{i}"] = {
            "type": "object",
            "properties": {"next": {"$ref": f"#/components/schemas/Chain{i + 1}"}},
        }
    else:
        schemas[f"Chain{i}"] = {"type": "string"}
doc["components"]["schemas"] = schemas
doc["paths"] = {"/deep": operation("deep", {"$ref": "#/components/schemas/Chain0"})}
dump("deep-ref-chain.yaml", doc)

# circular $ref web: A -> B -> C -> A
doc = base_spec()
doc["components"]["schemas"] = {
    "WebA": {"type": "object", "properties": {"b": {"$ref": "#/components/schemas/WebB"}}},
    "WebB": {"type": "object", "properties": {"c": {"$ref": "#/components/schemas/WebC"}}},
    "WebC": {"type": "object", "properties": {"a": {"$ref": "#/components/schemas/WebA"}}},
}
doc["paths"] = {"/web": operation("web", {"$ref": "#/components/schemas/WebA"})}
dump("circular-web.yaml", doc)

# catastrophic regex (nested quantifiers)
doc = base_spec()
doc["paths"] = {
    "/evil": {
        "get": {
            "operationId": "evil",
            "parameters": [
                {"name": "q", "in": "query", "schema": {"type": "string", "pattern": "^(a+)+$"}}
            ],
            "responses": {"200": {"description": "ok"}},
        }
    }
}
dump("evil-regex.yaml", doc)

# extreme constraint magnitudes
doc = base_spec()
doc["paths"] = {
    "/extreme": {
        "get": {
            "operationId": "extreme",
            "parameters": [
                {
                    "name": "q",
                    "in": "query",
                    "schema": {"type": "string", "maxLength": 999999999, "minLength": 0},
                }
            ],
            "responses": {"200": {"description": "ok"}},
        }
    }
}
dump("extreme-constraints.yaml", doc)

# hostile oauth2 tokenUrl: plain http at a link-local (metadata) address
doc = base_spec()
doc["components"]["securitySchemes"] = {
    "oauth": {
        "type": "oauth2",
        "flows": {"clientCredentials": {"tokenUrl": "http://169.254.169.254/latest/token", "scopes": {}}},
    }
}
doc["paths"] = {"/secured": operation("secured", extra={"security": [{"oauth": []}]})}
doc["security"] = [{"oauth": []}]
dump("hostile-token-url.yaml", doc)

# nested-object tower: 150 deep allOf nesting
doc = base_spec()
tower: dict = {"type": "string"}
for _ in range(150):
    tower = {"allOf": [tower]}
doc["components"]["schemas"] = {"Tower": tower}
doc["paths"] = {"/tower": operation("tower", {"$ref": "#/components/schemas/Tower"})}
dump("nested-tower.yaml", doc)

print("corpus complete")
