"""Story 6.14 — consolidated end-to-end verification against a live REST API.

Unlike the unit/integration suites, nothing here is mocked: a real threaded
HTTP server plays the upstream, the generated MCP server boots from the
representative spec, and a real MCP client exercises read, write, secured,
and failure paths over streamable HTTP — plus the same surface over a spawned
STDIO process. No credentials appear in recorded evidence.
"""

from __future__ import annotations

import asyncio
import json
import sys
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

import pytest
import uvicorn
import yaml
from fastmcp import Client
from fastmcp.client.transports import StdioTransport

from mcp_server.config.settings import Settings
from mcp_server.server import build_server
from mcp_server.transport.runner import build_http_app

E2E_API_KEY = "e2e-test-key-not-real"
E2E_SOURCE = Path(__file__).resolve().parents[1] / "src"

# ---------------------------------------------------------------------------
# Live upstream fixture: a real HTTP server with read, write, secured, and
# failure endpoints. Runs in a daemon thread on an ephemeral loopback port.
# ---------------------------------------------------------------------------


class UpstreamHandler(BaseHTTPRequestHandler):
    def log_message(self, *args):  # silence fixture chatter
        pass

    def _send(self, status: int, payload: dict | list | None) -> None:
        body = json.dumps(payload).encode() if payload is not None else b""
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _authorized(self) -> bool:
        return self.headers.get("X-Api-Key") == E2E_API_KEY

    def do_GET(self):  # noqa: N802 - stdlib handler API
        if self.path.startswith("/orders"):
            if not self._authorized():
                self._send(401, {"error": "unauthorized"})
                return
            if self.path == "/orders":
                self._send(200, [{"id": "o1", "amount": 12.5, "status": "pending"}])
            else:
                self._send(200, {"id": "o1", "amount": 12.5, "status": "paid"})
            return
        if self.path == "/fail":
            # hostile upstream reflects the credential back in its error body
            self._send(500, {"detail": f"backend exploded for key {self.headers.get('X-Api-Key')}"})
            return
        if self.path == "/health":
            self._send(200, {"status": "ok"})
            return
        self._send(404, {"error": "not found"})

    def do_POST(self):  # noqa: N802 - stdlib handler API
        if self.path == "/transfers":
            if not self._authorized():
                self._send(401, {"error": "unauthorized"})
                return
            length = int(self.headers.get("Content-Length", 0))
            payload = json.loads(self.rfile.read(length) or b"{}")
            try:
                amount = float(payload.get("amount", 0) or 0)
            except (TypeError, ValueError):
                amount = 0
            self._send(201, {"id": "t1", "amount": amount, "status": "pending"})
            return
        self._send(404, {"error": "not found"})


@pytest.fixture()
def live_upstream():
    server = ThreadingHTTPServer(("127.0.0.1", 0), UpstreamHandler)
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    yield f"http://127.0.0.1:{server.server_address[1]}"
    server.shutdown()
    thread.join(timeout=5)


@pytest.fixture()
def e2e_spec_file(tmp_path: Path, sample_spec) -> Path:
    spec_file = tmp_path / "spec.yaml"
    spec_file.write_text(yaml.safe_dump(sample_spec), encoding="utf-8")
    return spec_file


def make_settings(spec_file: Path, upstream_url: str) -> Settings:
    return Settings.model_validate(
        {
            "spec_source": str(spec_file),
            "upstream_base_url": upstream_url,
            "transport": "http",
            "authz_policy": {"default_write": "confirm", "rules": []},
        }
    )


@pytest.fixture()
def e2e_env(monkeypatch, e2e_spec_file: Path, live_upstream: str):
    monkeypatch.setenv("MCP_SPEC_SOURCE", str(e2e_spec_file))
    monkeypatch.setenv("MCP_UPSTREAM_BASE_URL", live_upstream)
    monkeypatch.setenv("MCP_CRED_APIKEY_API_KEY", E2E_API_KEY)
    monkeypatch.setenv("MCP_CONFIRMATION_TOKEN", "e2e-confirm")
    monkeypatch.setenv("MCP_AUTHZ_POLICY", json.dumps({"default_write": "confirm", "rules": []}))
    return live_upstream


# ---------------------------------------------------------------------------
# HTTP transport: full live path
# ---------------------------------------------------------------------------


@pytest.mark.asyncio
async def test_e2e_http_tool_surface_matches_spec(e2e_env, unused_tcp_port):
    settings = Settings()
    built = await build_server(settings)
    app = build_http_app(built.mcp, settings)
    server = uvicorn.Server(uvicorn.Config(app, host="127.0.0.1", port=unused_tcp_port, log_level="error"))
    task = asyncio.create_task(server.serve())
    for _ in range(50):
        if server.started:
            break
        await asyncio.sleep(0.05)
    assert server.started
    try:
        async with Client(f"http://127.0.0.1:{unused_tcp_port}/mcp") as client:
            tools = await client.list_tools()
            names = {t.name for t in tools}
            # read and write operations from the spec are all present
            assert {"listorders", "getorderbyid", "createtransfer", "deleteorder"} <= names
    finally:
        server.should_exit = True
        await task
        await built.executor.aclose()


@pytest.mark.asyncio
async def test_e2e_http_read_write_and_failure_paths(e2e_env, unused_tcp_port):
    settings = Settings()
    built = await build_server(settings)
    app = build_http_app(built.mcp, settings)
    server = uvicorn.Server(uvicorn.Config(app, host="127.0.0.1", port=unused_tcp_port, log_level="error"))
    task = asyncio.create_task(server.serve())
    for _ in range(50):
        if server.started:
            break
        await asyncio.sleep(0.05)
    assert server.started
    try:
        async with Client(f"http://127.0.0.1:{unused_tcp_port}/mcp") as client:
            # live read path: response comes from the real upstream server
            read = await client.call_tool("getorderbyid", {"orderId": "o1"})
            assert "o1" in read.content[0].text
            assert "paid" in read.content[0].text

            # write denied without confirmation
            denied = await client.call_tool(
                "createtransfer", {"amount": 10.0, "currency": "EUR"}, raise_on_error=False
            )
            assert denied.is_error

            # write executed with the confirmation token, live upstream confirms creation
            confirmed = await client.call_tool(
                "createtransfer",
                {"amount": 10.0, "currency": "EUR", "confirmation_token": "e2e-confirm"},
            )
            assert "t1" in confirmed.content[0].text
    finally:
        server.should_exit = True
        await task
        await built.executor.aclose()


@pytest.mark.asyncio
async def test_e2e_unreachable_upstream_surfaces_typed_sanitized_error(
    e2e_spec_file, tmp_path, monkeypatch, unused_tcp_port
):
    monkeypatch.setenv("MCP_SPEC_SOURCE", str(e2e_spec_file))
    # port 1 is unreachable by convention
    monkeypatch.setenv("MCP_UPSTREAM_BASE_URL", "http://127.0.0.1:1")
    monkeypatch.setenv("MCP_CRED_APIKEY_API_KEY", E2E_API_KEY)
    monkeypatch.setenv("MCP_CONFIRMATION_TOKEN", "e2e-confirm")
    monkeypatch.setenv("MCP_AUTHZ_POLICY", json.dumps({"default_write": "confirm", "rules": []}))
    built = await build_server(Settings())
    async with Client(built.mcp) as client:
        result = await client.call_tool("listorders", {"limit": 5}, raise_on_error=False)
        assert result.is_error
        text = result.content[0].text.lower()
        assert "upstream" in text
        assert E2E_API_KEY not in result.content[0].text
    await built.executor.aclose()


# ---------------------------------------------------------------------------
# STDIO transport: spawned real process, same surface
# ---------------------------------------------------------------------------


@pytest.mark.asyncio
async def test_e2e_stdio_transport_matches_http_surface(e2e_env):
    # build the real child-process environment from the monkeypatched values
    import os

    child_env = {
        key: os.environ[key]
        for key in (
            "MCP_SPEC_SOURCE",
            "MCP_UPSTREAM_BASE_URL",
            "MCP_CRED_APIKEY_API_KEY",
            "MCP_CONFIRMATION_TOKEN",
            "MCP_AUTHZ_POLICY",
        )
        if key in os.environ
    }
    child_env["MCP_TRANSPORT"] = "stdio"
    child_env["PYTHONPATH"] = str(E2E_SOURCE)

    transport = StdioTransport(
        command=sys.executable,
        args=["-m", "mcp_server"],
        env=child_env,
    )
    async with Client(transport) as client:
        tools = await client.list_tools()
        names = {t.name for t in tools}
        assert {"listorders", "getorderbyid", "createtransfer", "deleteorder"} <= names

        read = await client.call_tool("getorderbyid", {"orderId": "o1"})
        assert "o1" in read.content[0].text
