"""Story 6.10 — resources and prompts."""

from __future__ import annotations

import json
from pathlib import Path

import pytest
import yaml
from fastmcp import Client

from mcp_server.config.settings import Settings
from mcp_server.server import build_server


@pytest.fixture()
def env_setup(monkeypatch, tmp_path: Path, sample_spec) -> Path:
    spec_file = tmp_path / "spec.yaml"
    spec_file.write_text(yaml.safe_dump(sample_spec), encoding="utf-8")
    monkeypatch.setenv("MCP_SPEC_SOURCE", str(spec_file))
    monkeypatch.setenv("MCP_UPSTREAM_BASE_URL", "https://api.test")
    monkeypatch.setenv("MCP_CRED_APIKEY_API_KEY", "test-key")
    monkeypatch.setenv("MCP_CONFIRMATION_TOKEN", "confirm-me")
    return spec_file


@pytest.mark.asyncio
async def test_resources_listed_and_read(env_setup):
    built = await build_server(Settings())
    async with Client(built.mcp) as client:
        resources = await client.list_resources()
        uris = {str(r.uri) for r in resources}
        assert "openapi://spec" in uris
        assert "openapi://tools" in uris

        spec_content = await client.read_resource("openapi://spec")
        spec_doc = json.loads(spec_content[0].text)
        # sanitized: no servers block, apiKey scheme name only
        assert "servers" not in spec_doc
        assert spec_doc["components"]["securitySchemes"]["apiKey"]["type"] == "apiKey"

        tools_content = await client.read_resource("openapi://tools")
        catalog = json.loads(tools_content[0].text)
        assert any(t["tool"] == "getorderbyid" for t in catalog)
        assert any(t["requires_confirmation"] for t in catalog)
    await built.executor.aclose()


@pytest.mark.asyncio
async def test_prompts_resolve_with_args(env_setup):
    built = await build_server(Settings())
    async with Client(built.mcp) as client:
        prompts = await client.list_prompts()
        names = {p.name for p in prompts}
        assert "guide_getorderbyid" in names
        result = await client.get_prompt("guide_getorderbyid", {"orderId": "abc"})
        text = result.messages[0].content.text
        assert "getorderbyid" in text or "GET /orders" in text
    await built.executor.aclose()


@pytest.mark.asyncio
async def test_no_secret_material_in_resources(env_setup):
    built = await build_server(Settings())
    async with Client(built.mcp) as client:
        for uri in ("openapi://spec", "openapi://tools"):
            content = await client.read_resource(uri)
            assert "test-key" not in content[0].text
    await built.executor.aclose()
