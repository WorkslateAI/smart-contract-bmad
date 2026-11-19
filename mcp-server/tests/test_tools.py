"""Story 6.5 — generated tools listed/called through a real MCP client."""

from __future__ import annotations

import json
from pathlib import Path

import httpx
import pytest
import respx
import yaml
from fastmcp import Client

from mcp_server.config.settings import AuthzPolicy, Settings
from mcp_server.server import build_server


@pytest.fixture()
def env_setup(monkeypatch, tmp_path: Path, sample_spec) -> Path:
    spec_file = tmp_path / "spec.yaml"
    spec_file.write_text(yaml.safe_dump(sample_spec), encoding="utf-8")
    monkeypatch.setenv("MCP_SPEC_SOURCE", str(spec_file))
    monkeypatch.setenv("MCP_UPSTREAM_BASE_URL", "https://api.test")
    monkeypatch.setenv("MCP_CRED_APIKEY_API_KEY", "test-key")
    monkeypatch.setenv(
        "MCP_AUTHZ_POLICY",
        json.dumps({"default_write": "confirm", "rules": []}),
    )
    monkeypatch.setenv("MCP_CONFIRMATION_TOKEN", "confirm-me")
    return spec_file


@pytest.mark.asyncio
async def test_client_lists_tools_matching_spec(env_setup):
    settings = Settings()  # from env
    built = await build_server(settings)
    async with Client(built.mcp) as client:
        tools = await client.list_tools()
        names = {t.name for t in tools}
        assert "listorders" in names
        assert "getorderbyid" in names
        assert "createtransfer" in names
        # schema surfaced
        get_order = next(t for t in tools if t.name == "getorderbyid")
        assert "orderId" in get_order.inputSchema["properties"]
    await built.executor.aclose()


@pytest.mark.asyncio
async def test_tool_call_executes_upstream(env_setup):
    settings = Settings()
    built = await build_server(settings)
    with respx.mock(base_url="https://api.test") as router:
        route = router.get("/orders").mock(
            return_value=httpx.Response(200, json=[{"id": "o1", "amount": 12.5}])
        )
        async with Client(built.mcp) as client:
            result = await client.call_tool("listorders", {"limit": 5})
            assert "o1" in result.content[0].text
            # apiKey credential was injected into the upstream request
            last = route.calls.last.request
            assert last.headers["X-Api-Key"] == "test-key"
    await built.executor.aclose()


@pytest.mark.asyncio
async def test_validation_error_before_http(env_setup):
    settings = Settings()
    built = await build_server(settings)
    with respx.mock(base_url="https://api.test", assert_all_called=False) as router:
        route = router.get("/orders").mock(return_value=httpx.Response(200, json=[]))
        async with Client(built.mcp) as client:
            result = await client.call_tool("listorders", {"limit": 0}, raise_on_error=False)
            assert result.is_error
            assert "validation error" in result.content[0].text.lower()
            assert route.call_count == 0  # no HTTP call made
    await built.executor.aclose()


@pytest.mark.asyncio
async def test_spec_change_alters_tool_surface(env_setup, tmp_path, sample_spec):
    import copy

    spec2 = copy.deepcopy(sample_spec)
    spec2["paths"]["/new-resource"] = {
        "get": {
            "operationId": "listNew",
            "responses": {"200": {"description": "OK"}},
        }
    }
    env_setup.write_text(yaml.safe_dump(spec2), encoding="utf-8")
    settings = Settings()
    built = await build_server(settings)
    async with Client(built.mcp) as client:
        names = {t.name for t in await client.list_tools()}
        assert "listnew" in names
    await built.executor.aclose()


@pytest.mark.asyncio
async def test_denied_without_confirmation(env_setup):
    settings = Settings()
    built = await build_server(settings)
    async with Client(built.mcp) as client:
        result = await client.call_tool(
            "createtransfer", {"amount": "10.00", "currency": "USD"}, raise_on_error=False
        )
        assert result.is_error
        assert "authorization_denied" in result.content[0].text
    await built.executor.aclose()


@pytest.mark.asyncio
async def test_confirmed_write_executes(env_setup):
    settings = Settings()
    built = await build_server(settings)
    with respx.mock(base_url="https://api.test") as router:
        router.post("/transfers").mock(
            return_value=httpx.Response(201, json={"id": "t1", "amount": 10})
        )
        async with Client(built.mcp) as client:
            result = await client.call_tool(
                "createtransfer",
                {"amount": "10.00", "currency": "USD", "confirmation_token": "confirm-me"},
            )
            assert "t1" in result.content[0].text
    await built.executor.aclose()


@pytest.mark.asyncio
async def test_upstream_failure_sanitized(env_setup):
    settings = Settings()
    built = await build_server(settings)
    with respx.mock(base_url="https://api.test") as router:
        router.get("/orders/abc").mock(
            return_value=httpx.Response(404, json={"internal": "db-pass-1234"})
        )
        async with Client(built.mcp) as client:
            result = await client.call_tool("getorderbyid", {"orderId": "abc"}, raise_on_error=False)
            assert result.is_error
            assert "upstream_http_error" in result.content[0].text
    await built.executor.aclose()


@pytest.mark.asyncio
async def test_metrics_recorded(env_setup):
    settings = Settings()
    built = await build_server(settings)
    with respx.mock(base_url="https://api.test") as router:
        router.get("/orders").mock(return_value=httpx.Response(200, json=[]))
        async with Client(built.mcp) as client:
            await client.call_tool("listorders", {})
            snapshot = built.metrics.snapshot()
            assert snapshot["listorders"]["calls"] == 1
            assert snapshot["listorders"]["errors"] == 0
    await built.executor.aclose()
