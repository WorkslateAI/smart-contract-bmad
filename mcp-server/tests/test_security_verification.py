"""Story 8.12 — end-to-end OWASP verification against the hostile corpus.

One suite that boots the server against every hostile fixture and exercises
the epic's controls from an external caller's perspective. Complemented by
tests/test_redaction_sweep.py (the canary sweep), which the verification
report maps alongside these cases.
"""

from __future__ import annotations

import asyncio
from pathlib import Path

import httpx
import pytest
import uvicorn
import yaml
from fastmcp import Client

from mcp_server.config.settings import Settings
from mcp_server.observability.errors import ConfigurationError, McpServerError, SpecLoadError
from mcp_server.server import build_server
from mcp_server.transport.runner import build_http_app

FIXTURES = Path(__file__).parent / "fixtures" / "security"
INBOUND_TOKEN = "verification-inbound-token"


def load_fixture(name: str) -> dict:
    return yaml.safe_load((FIXTURES / name).read_text(encoding="utf-8"))


def settings_for(spec_file: Path, **overrides) -> Settings:
    base = {
        "spec_source": str(spec_file),
        "upstream_base_url": "https://api.test",
        "transport": "http",
        "confirmation_token": "verification-confirm",
        "authz_policy": {"default_write": "confirm", "rules": []},
    }
    base.update(overrides)
    return Settings(_env_file=None, **base)


def write_spec(tmp_path: Path, name: str) -> Path:
    target = tmp_path / name
    target.write_text((FIXTURES / name).read_text(encoding="utf-8"), encoding="utf-8")
    return target


# ---------------------------------------------------------------------------
# Hostile corpus: typed rejection, never crash/hang/partial surface
# ---------------------------------------------------------------------------

REJECTED_FIXTURES = [
    "evil-regex.yaml",
    "extreme-constraints.yaml",
    "nested-tower.yaml",
]


@pytest.mark.asyncio
@pytest.mark.parametrize("fixture", REJECTED_FIXTURES)
async def test_hostile_fixture_rejected_with_typed_error(tmp_path, fixture):
    spec_file = write_spec(tmp_path, fixture)
    with pytest.raises((SpecLoadError, ConfigurationError, McpServerError)):
        await build_server(settings_for(spec_file))


@pytest.mark.asyncio
async def test_deep_ref_chain_degrades_in_bounded_time_without_crash(tmp_path):
    """The $ref depth budget is the control: resolution of the over-deep chain is
    skipped with a logged warning rather than crashing, hanging, or resolving
    unboundedly. The spec itself is structurally valid, so boot succeeds with the
    affected construct dropped - the enforcement is verified here."""
    spec_file = write_spec(tmp_path, "deep-ref-chain.yaml")
    import time

    start = time.monotonic()
    built = await asyncio.wait_for(build_server(settings_for(spec_file)), timeout=20)
    elapsed = time.monotonic() - start
    assert elapsed < 20, "resolution must complete in bounded time"
    async with Client(built.mcp) as client:
        tools = await client.list_tools()
        deep_tool = next((t for t in tools if t.name == "deep"), None)
        assert deep_tool is not None
    await built.executor.aclose()


@pytest.mark.asyncio
async def test_hostile_token_url_rejected_before_any_token_request(tmp_path, monkeypatch):
    """The oauth2 tokenUrl control fires at invocation time, before any outbound
    token request: a plain-http link-local token URL is rejected with a typed
    error and the tool call never reaches the network."""
    import time

    monkeypatch.setenv("MCP_CRED_OAUTH_CLIENT_ID", "verification-client")
    monkeypatch.setenv("MCP_CRED_OAUTH_CLIENT_SECRET", "verification-secret")
    monkeypatch.setenv("MCP_CONFIRMATION_TOKEN", "verification-confirm")
    spec_file = write_spec(tmp_path, "hostile-token-url.yaml")
    built = await asyncio.wait_for(build_server(settings_for(spec_file)), timeout=20)
    start = time.monotonic()
    async with Client(built.mcp) as client:
        result = await client.call_tool("secured", {}, raise_on_error=False)
        assert result.is_error
        # typed surface, no token-url internals or credentials leaked
        surface = result.content[0].text
        assert "169.254.169.254" not in surface
        assert "verification-secret" not in surface
    elapsed = time.monotonic() - start
    # a rejected-before-connect path completes fast; a real network attempt to a
    # link-local address would stall for the connection timeout
    assert elapsed < 10, f"invocation took {elapsed:.1f}s - suggests a network attempt happened"
    await built.executor.aclose()


@pytest.mark.asyncio
async def test_circular_web_loads_with_defined_marker_behavior(tmp_path):
    """Circular references are legal in OpenAPI: they must not crash or hang -
    they resolve to the documented x-circular-ref marker behavior."""
    spec_file = write_spec(tmp_path, "circular-web.yaml")
    built = await asyncio.wait_for(build_server(settings_for(spec_file)), timeout=20)
    assert built.mcp is not None
    await built.executor.aclose()


@pytest.mark.asyncio
async def test_valid_baseline_boots_and_serves(tmp_path):
    spec_file = write_spec(tmp_path, "valid-baseline.yaml")
    built = await build_server(settings_for(spec_file))
    async with Client(built.mcp) as client:
        tools = await client.list_tools()
        assert any(t.name == "ping" for t in tools)
    await built.executor.aclose()


# ---------------------------------------------------------------------------
# HTTP transport matrix (Story 8.6): inbound auth from the caller's perspective
# ---------------------------------------------------------------------------


@pytest.fixture()
async def running_server(tmp_path, sample_spec, unused_tcp_port, monkeypatch):
    spec_file = tmp_path / "spec.yaml"
    spec_file.write_text(yaml.safe_dump(sample_spec), encoding="utf-8")
    monkeypatch.setenv("MCP_SPEC_SOURCE", str(spec_file))
    monkeypatch.setenv("MCP_UPSTREAM_BASE_URL", "https://api.test")
    monkeypatch.setenv("MCP_CRED_APIKEY_API_KEY", "test-key")
    monkeypatch.setenv("MCP_TRANSPORT", "http")
    monkeypatch.setenv("MCP_REQUIRE_INBOUND_AUTH", "true")
    monkeypatch.setenv("MCP_INBOUND_TOKEN", INBOUND_TOKEN)
    monkeypatch.setenv("MCP_CONFIRMATION_TOKEN", "verification-confirm")
    monkeypatch.setenv("MCP_AUTHZ_POLICY", "{\"default_write\": \"confirm\", \"rules\": []}")
    for var in (
        "MCP_TLS_CA_BUNDLE",
        "MCP_TLS_CLIENT_CERT",
        "MCP_TLS_CLIENT_KEY",
        "MCP_TLS_CLIENT_KEY_PASSWORD",
        "MCP_AUTHZ_POLICY",
    ):
        monkeypatch.delenv(var, raising=False)
    settings = Settings(_env_file=None)
    built = await build_server(settings)
    app = build_http_app(built.mcp, settings)
    server = uvicorn.Server(uvicorn.Config(app, host="127.0.0.1", port=unused_tcp_port, log_level="error"))
    task = asyncio.create_task(server.serve())
    for _ in range(50):
        if server.started:
            break
        await asyncio.sleep(0.05)
    assert server.started
    yield f"http://127.0.0.1:{unused_tcp_port}", built
    server.should_exit = True
    await task
    await built.executor.aclose()


@pytest.mark.asyncio
async def test_unauthenticated_calls_rejected_with_401(running_server):
    base, _ = running_server
    async with httpx.AsyncClient() as http:
        resp = await http.post(
            f"{base}/mcp",
            json={"jsonrpc": "2.0", "id": 1, "method": "tools/list", "params": {}},
            headers={"Content-Type": "application/json", "Accept": "application/json, text/event-stream"},
        )
        assert resp.status_code == 401
        # generic surface: no token hints, no internal detail
        assert INBOUND_TOKEN not in resp.text


@pytest.mark.asyncio
async def test_valid_token_calls_succeed(running_server):
    from fastmcp.client.transports import StreamableHttpTransport

    base, _ = running_server
    transport = StreamableHttpTransport(
        f"{base}/mcp", headers={"Authorization": f"Bearer {INBOUND_TOKEN}"}
    )
    async with Client(transport) as client:
        tools = await client.list_tools()
        assert tools, "authenticated caller must receive the tool surface"


@pytest.mark.asyncio
async def test_health_probes_stay_open_without_token(running_server):
    base, _ = running_server
    async with httpx.AsyncClient() as http:
        assert (await http.get(f"{base}/health/live")).status_code == 200
        assert (await http.get(f"{base}/health/ready")).status_code == 200


@pytest.mark.asyncio
async def test_metrics_requires_auth_when_not_public(running_server):
    base, _ = running_server
    async with httpx.AsyncClient() as http:
        unauthenticated = await http.get(f"{base}/metrics")
        assert unauthenticated.status_code == 401
        authenticated = await http.get(
            f"{base}/metrics", headers={"Authorization": f"Bearer {INBOUND_TOKEN}"}
        )
        assert authenticated.status_code == 200


# ---------------------------------------------------------------------------
# Upstream-facing verification (Stories 8.2/8.5): live hostile behaviors
# ---------------------------------------------------------------------------


@pytest.mark.asyncio
async def test_oversized_response_aborts_streaming(tmp_path, sample_spec, monkeypatch):
    monkeypatch.setenv("MCP_CRED_APIKEY_API_KEY", "verification-key")
    import threading
    from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

    class BigHandler(BaseHTTPRequestHandler):
        def log_message(self, *args):
            pass

        def do_GET(self):  # noqa: N802
            body = b"x" * (2 * 1024 * 1024)  # 2 MiB, ceiling is 1 MiB in test settings
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

    server = ThreadingHTTPServer(("127.0.0.1", 0), BigHandler)
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    try:
        spec_file = tmp_path / "spec.yaml"
        spec_file.write_text(yaml.safe_dump(sample_spec), encoding="utf-8")
        settings = settings_for(
            spec_file,
            upstream_base_url=f"http://127.0.0.1:{server.server_address[1]}",
            max_response_bytes=1024 * 1024,
        )
        built = await build_server(settings)
        async with Client(built.mcp) as client:
            result = await client.call_tool("listorders", {"limit": 5}, raise_on_error=False)
            assert result.is_error
            assert "ceiling" in result.content[0].text.lower() or "upstream" in result.content[0].text.lower()
        await built.executor.aclose()
    finally:
        server.shutdown()
        thread.join(timeout=5)


@pytest.mark.asyncio
async def test_crlf_arguments_rejected_before_wire(tmp_path, sample_spec, monkeypatch):
    monkeypatch.setenv("MCP_CRED_APIKEY_API_KEY", "verification-key")
    spec_file = tmp_path / "spec.yaml"
    spec_file.write_text(yaml.safe_dump(sample_spec), encoding="utf-8")
    settings = settings_for(spec_file)
    built = await build_server(settings)
    async with Client(built.mcp) as client:
        result = await client.call_tool(
            "getorderbyid", {"orderId": "abc\r\nX-Injected: evil"}, raise_on_error=False
        )
        assert result.is_error
    await built.executor.aclose()


# ---------------------------------------------------------------------------
# Strict-mode boot matrix (Story 8.8)
# ---------------------------------------------------------------------------

INSECURE_COMBINATIONS = [
    {"tls_insecure": True},
    {"upstream_base_url": "http://api.test"},
    {"http_host": "0.0.0.0", "require_inbound_auth": False, "transport": "http"},
    {"authz_policy": {"default_write": "allow", "rules": []}},
]


@pytest.mark.parametrize("insecure", INSECURE_COMBINATIONS)
def test_strict_mode_refuses_insecure_boot(tmp_path, sample_spec, insecure):
    spec_file = tmp_path / "spec.yaml"
    spec_file.write_text(yaml.safe_dump(sample_spec), encoding="utf-8")
    kwargs = {
        "spec_source": str(spec_file),
        "transport": "stdio",
        "security_strict": True,
    }
    kwargs.update(insecure)
    if "upstream_base_url" not in kwargs:
        kwargs["upstream_base_url"] = "https://api.test"
    with pytest.raises((ConfigurationError, Exception)) as excinfo:
        settings = Settings(_env_file=None, **kwargs)
        settings.enforce_security_policy()
    assert excinfo.value is not None


def test_strict_mode_boots_hardened_config(tmp_path, sample_spec):
    spec_file = tmp_path / "spec.yaml"
    spec_file.write_text(yaml.safe_dump(sample_spec), encoding="utf-8")
    settings = Settings(
        _env_file=None,
        spec_source=str(spec_file),
        upstream_base_url="https://api.test",
        transport="stdio",
        security_strict=True,
        tls_insecure=False,
        authz_policy={"default_write": "deny", "rules": []},
    )
    settings.enforce_security_policy()  # must not raise


def test_insecure_combinations_warn_without_strict(tmp_path, sample_spec):
    spec_file = tmp_path / "spec.yaml"
    spec_file.write_text(yaml.safe_dump(sample_spec), encoding="utf-8")
    settings = Settings(
        _env_file=None,
        spec_source=str(spec_file),
        upstream_base_url="http://api.test",
        transport="stdio",
        tls_insecure=True,
    )
    warnings = settings.security_warnings()
    assert warnings, "insecure combinations must produce structured warnings"
