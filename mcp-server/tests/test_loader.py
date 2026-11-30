"""Story 6.2 — spec ingestion and validation."""

from __future__ import annotations

import json
from pathlib import Path

import pytest
import yaml

from mcp_server.observability.errors import SpecLoadError
from mcp_server.parsing.loader import (
    SpecFetchPolicy,
    load_spec,
    load_validated_spec,
    validate_spec,
)


@pytest.mark.asyncio
async def test_loads_valid_json_spec(tmp_path: Path, sample_spec):
    spec_file = tmp_path / "spec.json"
    spec_file.write_text(json.dumps(sample_spec), encoding="utf-8")
    doc = await load_validated_spec(str(spec_file))
    assert doc["openapi"].startswith("3.")


@pytest.mark.asyncio
async def test_loads_valid_yaml_spec(tmp_path: Path, sample_spec):
    spec_file = tmp_path / "spec.yaml"
    spec_file.write_text(yaml.safe_dump(sample_spec), encoding="utf-8")
    doc = await load_validated_spec(str(spec_file))
    assert doc["info"]["title"] == "Sample Orders API"


@pytest.mark.asyncio
async def test_rejects_swagger_2(tmp_path: Path):
    spec_file = tmp_path / "swagger.yaml"
    spec_file.write_text("swagger: '2.0'\ninfo: {title: x, version: '1'}\npaths: {}")
    with pytest.raises(SpecLoadError, match="Swagger"):
        await load_validated_spec(str(spec_file))


@pytest.mark.asyncio
async def test_rejects_non_openapi_document(tmp_path: Path):
    spec_file = tmp_path / "not-spec.yaml"
    spec_file.write_text("some: yaml\ndocument: true")
    with pytest.raises(SpecLoadError, match="OpenAPI 3.x"):
        await load_validated_spec(str(spec_file))


@pytest.mark.asyncio
async def test_rejects_malformed_document(tmp_path: Path):
    spec_file = tmp_path / "broken.json"
    spec_file.write_text("{unclosed: [brace", encoding="utf-8")
    with pytest.raises(SpecLoadError):
        await load_validated_spec(str(spec_file))


@pytest.mark.asyncio
async def test_rejects_missing_file(tmp_path: Path):
    with pytest.raises(SpecLoadError, match="Could not read"):
        await load_spec(str(tmp_path / "nope.yaml"))


@pytest.mark.asyncio
async def test_rejects_unreachable_url():
    policy = SpecFetchPolicy(allow_insecure_http=True, block_private_ips=False)
    with pytest.raises(SpecLoadError, match="Could not fetch"):
        await load_spec("http://127.0.0.1:1/spec.yaml", timeout=2.0, policy=policy)


def test_rejects_invalid_openapi_structure(sample_spec):
    broken = dict(sample_spec)
    broken["paths"] = "not-an-object"
    with pytest.raises(SpecLoadError):
        validate_spec(broken, "inline")
