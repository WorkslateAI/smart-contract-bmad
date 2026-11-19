"""Stories 6.11/6.14 — streamable-HTTP transport + health endpoints."""

from __future__ import annotations

import json
from pathlib import Path

import httpx
import pytest
import respx
import uvicorn
import yaml
from fastmcp import Client

from mcp_server.config.settings import Settings
from mcp_server.server import build_server
from mcp_server.transport.runner import build_http_app


@pytest.fixture()
def env_setup(monkeypatch, tmp_path: Path, sample_spec) -> Path:
    spec_file = tmp_path / "spec.yaml"
    spec_file.write_text(yaml.safe_dump(sample_spec), encoding="utf-8")
    monkeypatch.setenv("MCP_SPEC_SOURCE", str(spec_file))
    monkeypatch.setenv("MCP_UPSTREAM_BASE_URL", "https://api.test")
    monkeypatch.setenv("MCP_CRED_APIKEY_API_KEY", "test-key")
    monkeypatch.setenv("MCP_TRANSPORT", "http")
    monkeypatch.setenv("MCP_AUTHZ_POLICY", json.dumps({"default_write": "confirm"}))
    monkeypatch.setenv("MCP_CONFIRMATION_TOKEN", "confirm-me")
    return spec_file


@pytest.mark.asyncio
async def test_http_transport_serves_tools(env_setup, unused_tcp_port):
    settings = Settings()
    built = await build_server(settings)
    app = build_http_app(built.mcp, settings)
    port = unused_tcp_port
    config = uvicorn.Config(app, host="127.0.0.1", port=port, log_level="error")
    server = uvicorn.Server(config)

    import asyncio

    task = asyncio.create_task(server.serve())
    # wait for startup
    for _ in range(50):
        if server.started:
            break
        await asyncio.sleep(0.05)
    assert server.started

    try:
        base = f"http://127.0.0.1:{port}"
        # health endpoints
        async with httpx.AsyncClient() as http:
            assert (await http.get(f"{base}/health/live")).status_code == 200
            assert (await http.get(f"{base}/health/ready")).status_code == 200
            assert (await http.get(f"{base}/metrics")).status_code == 200

        with respx.mock(
            base_url="https://api.test", assert_all_mocked=False
        ) as router:
            router.get("/orders").mock(return_value=httpx.Response(200, json=[]))
            async with Client(f"{base}/mcp/") as client:
                tools = await client.list_tools()
                assert any(t.name == "listorders" for t in tools)
                result = await client.call_tool("listorders", {})
                assert not result.is_error
                # denied write fails identically over HTTP
                denied = await client.call_tool(
                    "createtransfer",
                    {"amount": "5", "currency": "USD"},
                    raise_on_error=False,
                )
                assert denied.is_error
                assert "authorization_denied" in denied.content[0].text
    finally:
        server.should_exit = True
        await task
        await built.executor.aclose()
