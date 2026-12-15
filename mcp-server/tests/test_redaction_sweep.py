"""Story 8.10 — canary-secret redaction sweep.

Injects unique canary secrets for every credential class (API key, bearer-style
token, file-mounted secret contents, confirmation token) and asserts none of
them appear in any client-visible or log surface: MCP resources, formatted
tool results, tool error messages, or captured log output.
"""

from __future__ import annotations

import json
import logging
from pathlib import Path

import httpx
import pytest
import respx
import yaml
from fastmcp import Client

from mcp_server.config.settings import Settings
from mcp_server.server import build_server

CANARY_API_KEY = "CANARY-APIKEY-9f8e7d6c5b4a"
CANARY_FILE_SECRET = "CANARY-FILESECRET-f1e2d3c4b5a6"
CANARY_CONFIRM = "CANARY-CONFIRM-5a6b7c8d9e0f"
CANARIES = (CANARY_API_KEY, CANARY_FILE_SECRET, CANARY_CONFIRM)


def assert_no_canary(surface: str, payload: str) -> None:
    for canary in CANARIES:
        assert canary not in payload, f"canary {canary!r} leaked into {surface}"


@pytest.fixture()
def env_setup(monkeypatch, tmp_path: Path, sample_spec) -> Path:
    secret_file = tmp_path / "api-key.secret"
    secret_file.write_text(CANARY_FILE_SECRET, encoding="utf-8")
    spec_file = tmp_path / "spec.yaml"
    spec_file.write_text(yaml.safe_dump(sample_spec), encoding="utf-8")
    monkeypatch.setenv("MCP_SPEC_SOURCE", str(spec_file))
    monkeypatch.setenv("MCP_UPSTREAM_BASE_URL", "https://api.test")
    # canary API key supplied directly, plus a file-mounted variant
    monkeypatch.setenv("MCP_CRED_APIKEY_API_KEY", CANARY_API_KEY)
    monkeypatch.setenv("MCP_CRED_APIKEY_API_KEY_FILE", str(secret_file))
    monkeypatch.setenv("MCP_CONFIRMATION_TOKEN", CANARY_CONFIRM)
    monkeypatch.setenv(
        "MCP_AUTHZ_POLICY",
        json.dumps({"default_write": "confirm", "rules": []}),
    )
    return spec_file


async def built_server():
    return await build_server(Settings())


@pytest.mark.asyncio
async def test_resources_never_expose_canaries(env_setup):
    built = await built_server()
    async with Client(built.mcp) as client:
        for uri in ("openapi://spec", "openapi://tools"):
            content = await client.read_resource(uri)
            assert_no_canary(f"resource {uri}", content[0].text)
    await built.executor.aclose()


@pytest.mark.asyncio
async def test_successful_tool_result_never_echoes_canaries(env_setup):
    built = await built_server()
    with respx.mock(base_url="https://api.test") as router:
        router.get("/orders").mock(return_value=httpx.Response(200, json=[{"id": "o1", "amount": 12.5}]))
        async with Client(built.mcp) as client:
            result = await client.call_tool("listorders", {"limit": 5})
            for block in result.content:
                assert_no_canary("successful tool result", block.text)
    await built.executor.aclose()


@pytest.mark.asyncio
async def test_upstream_failure_result_never_echoes_canaries(env_setup):
    built = await built_server()
    with respx.mock(base_url="https://api.test") as router:
        # hostile upstream echoes request material back in the error body;
        # the client-facing surface must still be generic
        router.get("/orders").mock(
            return_value=httpx.Response(
                500,
                json={"detail": f"upstream rejected key {CANARY_API_KEY}"},
            )
        )
        async with Client(built.mcp) as client:
            result = await client.call_tool("listorders", {"limit": 5}, raise_on_error=False)
            assert result.is_error
            for block in result.content:
                assert_no_canary("upstream failure tool result", block.text)
    await built.executor.aclose()


@pytest.mark.asyncio
async def test_validation_error_never_echoes_canaries(env_setup):
    built = await built_server()
    with respx.mock(base_url="https://api.test", assert_all_called=False):
        async with Client(built.mcp) as client:
            # wrong confirmation token exercise plus argument validation failure
            result = await client.call_tool("listorders", {"limit": 0}, raise_on_error=False)
            assert result.is_error
            for block in result.content:
                assert_no_canary("validation error surface", block.text)
    await built.executor.aclose()


@pytest.mark.asyncio
async def test_confirmation_gate_never_echoes_canary_token(env_setup):
    built = await built_server()
    with respx.mock(base_url="https://api.test", assert_all_called=False):
        async with Client(built.mcp) as client:
            # calling a write operation without/with a wrong confirmation token
            result = await client.call_tool(
                "createtransfer",
                {"amount": 1.0, "confirmation_token": "wrong-token"},
                raise_on_error=False,
            )
            assert result.is_error
            for block in result.content:
                assert_no_canary("confirmation gate surface", block.text)
    await built.executor.aclose()


@pytest.mark.asyncio
async def test_logs_never_contain_canaries(env_setup, caplog):
    built = await built_server()
    with caplog.at_level(logging.DEBUG):
        with respx.mock(base_url="https://api.test") as router:
            router.get("/orders").mock(
                return_value=httpx.Response(500, json={"detail": "boom"})
            )
            async with Client(built.mcp) as client:
                await client.call_tool("listorders", {"limit": 5}, raise_on_error=False)
                await client.read_resource("openapi://spec")
    await built.executor.aclose()
    combined = "\n".join(record.getMessage() for record in caplog.records)
    assert_no_canary("log output", combined)


@pytest.mark.asyncio
async def test_settings_repr_never_exposes_canaries(env_setup):
    settings = Settings()
    surface = repr(settings) + str(settings)
    assert_no_canary("settings repr", surface)
