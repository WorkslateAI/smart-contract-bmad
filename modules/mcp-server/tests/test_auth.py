"""Story 6.7 — upstream authentication strategies."""

from __future__ import annotations

import httpx
import pytest

from mcp_server.observability.errors import UpstreamAuthError
from mcp_server.parsing.model import (
    Operation,
    ParsedApi,
    SecurityRequirement,
    SecuritySchemeInfo,
)
from mcp_server.security.auth import AuthRegistry, OAuth2ClientCredentials
from mcp_server.security.credentials import env_key_for_scheme, resolve_secret


def _api_with(schemes: dict[str, SecuritySchemeInfo]) -> ParsedApi:
    return ParsedApi(operations=(), security_schemes=schemes)


def test_apikey_header_injection(monkeypatch):
    monkeypatch.setenv(env_key_for_scheme("apiKey", "API_KEY"), "secret-key")
    api = _api_with(
        {"apiKey": SecuritySchemeInfo(name="apiKey", type="apiKey", api_key_name="X-Api-Key", api_key_in="header")}
    )
    registry = AuthRegistry(api)
    op = Operation(
        name="op", method="GET", path="/x",
        security=(SecurityRequirement(schemes={"apiKey": []}),),
    )
    strategies = registry.strategies_for(op)
    request = {"headers": {}, "params": [], "cookies": {}}
    for s in strategies:
        s.apply(request)
    assert request["headers"]["X-Api-Key"] == "secret-key"


def test_bearer_token_injection(monkeypatch):
    monkeypatch.setenv(env_key_for_scheme("auth", "TOKEN"), "tok123")
    api = _api_with(
        {"auth": SecuritySchemeInfo(name="auth", type="http", http_scheme="bearer")}
    )
    registry = AuthRegistry(api)
    op = Operation(
        name="op", method="GET", path="/x",
        security=(SecurityRequirement(schemes={"auth": []}),),
    )
    request = {"headers": {}, "params": [], "cookies": {}}
    for s in registry.strategies_for(op):
        s.apply(request)
    assert request["headers"]["Authorization"] == "Bearer tok123"


def test_bearer_prefixed_token_used_verbatim(monkeypatch):
    # Env var carries the full header payload — must not be double-prefixed.
    monkeypatch.setenv(env_key_for_scheme("auth", "TOKEN"), "Bearer jwt.abc.def")
    api = _api_with(
        {"auth": SecuritySchemeInfo(name="auth", type="http", http_scheme="bearer")}
    )
    registry = AuthRegistry(api)
    op = Operation(
        name="op", method="GET", path="/x",
        security=(SecurityRequirement(schemes={"auth": []}),),
    )
    request = {"headers": {}, "params": [], "cookies": {}}
    for s in registry.strategies_for(op):
        s.apply(request)
    assert request["headers"]["Authorization"] == "Bearer jwt.abc.def"


def test_missing_credential_fails_fast(monkeypatch):
    monkeypatch.delenv(env_key_for_scheme("apiKey", "API_KEY"), raising=False)
    monkeypatch.delenv(env_key_for_scheme("apiKey", "API_KEY_FILE"), raising=False)
    api = _api_with(
        {"apiKey": SecuritySchemeInfo(name="apiKey", type="apiKey", api_key_name="X", api_key_in="header")}
    )
    registry = AuthRegistry(api)
    op = Operation(
        name="op", method="GET", path="/x",
        security=(SecurityRequirement(schemes={"apiKey": []}),),
    )
    with pytest.raises(UpstreamAuthError, match="Missing credential"):
        registry.strategies_for(op)


def test_no_security_callable_without_credentials():
    api = _api_with({})
    registry = AuthRegistry(api)
    op = Operation(name="op", method="GET", path="/x", security=())
    assert registry.strategies_for(op) == []


def test_secret_from_file(monkeypatch, tmp_path):
    secret_file = tmp_path / "key.txt"
    secret_file.write_text("file-secret\n", encoding="utf-8")
    monkeypatch.setenv("MCP_CRED_TEST_API_KEY_FILE", str(secret_file))
    secret = resolve_secret("MCP_CRED_TEST_API_KEY")
    assert secret is not None
    assert secret.get_secret_value() == "file-secret"


@pytest.mark.asyncio
async def test_oauth2_token_cached_and_refreshed():
    calls = 0

    async def handler(request):
        nonlocal calls
        calls += 1
        return httpx.Response(200, json={"access_token": "t1", "expires_in": 3600})

    client = httpx.AsyncClient(transport=httpx.MockTransport(handler))
    provider = OAuth2ClientCredentials(
        "https://idp.test/token", "cid", __import__("pydantic").SecretStr("cs"), http_client=client
    )
    t1 = await provider.token()
    t2 = await provider.token()
    assert t1 == t2 == "t1"
    assert calls == 1  # cached — no duplicate token request
    await client.aclose()


@pytest.mark.asyncio
async def test_oauth2_token_failure_typed():
    async def handler(request):
        return httpx.Response(401, json={"error": "bad"})

    client = httpx.AsyncClient(transport=httpx.MockTransport(handler))
    provider = OAuth2ClientCredentials(
        "https://idp.test/token", "cid", __import__("pydantic").SecretStr("cs"), http_client=client
    )
    with pytest.raises(UpstreamAuthError):
        await provider.token()
    await client.aclose()
