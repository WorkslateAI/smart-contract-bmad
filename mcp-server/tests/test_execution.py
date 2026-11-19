"""Story 6.6 — async HTTPX execution layer."""

from __future__ import annotations

import ssl

import httpx
import pytest
import respx

from mcp_server.config.settings import Settings
from mcp_server.execution.client import RestExecutor
from mcp_server.execution.request import PreparedRequest, build_request
from mcp_server.observability.errors import (
    ConfigurationError,
    UpstreamHttpError,
    UpstreamTransportError,
)
from mcp_server.parsing.model import Operation, RequestBody


def _settings() -> Settings:
    return Settings.model_validate(
        {"spec_source": "x", "upstream_base_url": "https://api.test"}
    )


def _op(method="GET", path="/orders/{id}", **kw) -> Operation:
    return Operation(name="op", method=method, path=path, **kw)


@pytest.mark.asyncio
async def test_path_substitution_and_query():
    op = _op()
    request = build_request(
        op,
        {"id": "abc/1", "limit": 5, "note": None},
        {"id": "id", "limit": "limit", "note": "note"},
        {"id": "path", "limit": "query", "note": "query"},
    )
    assert request.path == "/orders/abc%2F1"
    assert ("limit", "5") in request.params
    assert ("note", "5") not in request.params  # None skipped


@pytest.mark.asyncio
async def test_execute_get_returns_json():
    executor = RestExecutor(_settings())
    with respx.mock(base_url="https://api.test") as router:
        router.get("/orders").mock(return_value=httpx.Response(200, json=[{"id": "1"}]))
        op = _op(path="/orders")
        status, body = await executor.execute(op, PreparedRequest("GET", "/orders"))
        assert status == 200
        assert body == [{"id": "1"}]
    await executor.aclose()


@pytest.mark.asyncio
async def test_non2xx_maps_to_typed_error():
    executor = RestExecutor(_settings())
    with respx.mock(base_url="https://api.test") as router:
        router.get("/boom").mock(
            return_value=httpx.Response(500, json={"secret": "x"})
        )
        with pytest.raises(UpstreamHttpError) as err:
            await executor.execute(
                _op(path="/boom"), PreparedRequest("GET", "/boom")
            )
        assert err.value.status == 500
    await executor.aclose()


@pytest.mark.asyncio
async def test_timeout_maps_to_transport_error():
    executor = RestExecutor(_settings())
    with respx.mock(base_url="https://api.test") as router:
        router.get("/slow").mock(side_effect=httpx.TimeoutException("t"))
        with pytest.raises(UpstreamTransportError):
            await executor.execute(_op(path="/slow"), PreparedRequest("GET", "/slow"))
    await executor.aclose()


@pytest.mark.asyncio
async def test_retry_only_safe_methods():
    settings = _settings()
    executor = RestExecutor(settings)
    with respx.mock(base_url="https://api.test") as router:
        route = router.post("/submit").mock(
            side_effect=httpx.ConnectError("down")
        )
        post_op = _op(method="POST", path="/submit")
        with pytest.raises(UpstreamTransportError):
            await executor.execute(post_op, PreparedRequest("POST", "/submit"))
        assert route.call_count == 1  # POST never retried
    await executor.aclose()


@pytest.mark.asyncio
async def test_safe_method_retries():
    executor = RestExecutor(_settings())
    calls = 0

    def flaky(request):
        nonlocal calls
        calls += 1
        return httpx.Response(200 if calls > 1 else 503, json={"ok": calls > 1})

    with respx.mock(base_url="https://api.test") as router:
        router.get("/flaky").mock(side_effect=flaky)
        status, body = await executor.execute(
            _op(path="/flaky"), PreparedRequest("GET", "/flaky")
        )
        assert status == 200
        assert calls == 2  # retried after the 503
    await executor.aclose()


@pytest.mark.asyncio
async def test_form_body_encoded():
    op = _op(
        method="POST",
        path="/form",
        request_body=RequestBody(
            required=True,
            media_types={"application/x-www-form-urlencoded": {"type": "object"}},
        ),
    )
    request = build_request(
        op, {"a": "1"}, {"a": "a"}, {"a": "body"}
    )
    assert request.form_body == {"a": "1"}


# --- upstream TLS / mTLS (Story 6.7 gap) ---


def test_tls_key_without_cert_rejected():
    with pytest.raises(ConfigurationError, match="TLS_CLIENT_CERT"):
        Settings.model_validate(
            {
                "spec_source": "x",
                "upstream_base_url": "https://api.test",
                "tls_client_cert": None,
                "tls_client_key": "client-key.pem",
            }
        )


def test_tls_insecure_conflicts_with_ca_bundle():
    with pytest.raises(ConfigurationError, match="TLS_INSECURE"):
        Settings.model_validate(
            {
                "spec_source": "x",
                "upstream_base_url": "https://api.test",
                "tls_insecure": True,
                "tls_ca_bundle": "ca.pem",
            }
        )


def test_default_context_verifies():
    ctx = _settings().upstream_ssl_context()
    assert ctx.verify_mode == ssl.CERT_REQUIRED
    assert ctx.check_hostname is True


def test_insecure_context_disables_verification():
    settings = Settings.model_validate(
        {
            "spec_source": "x",
            "upstream_base_url": "https://api.test",
            "tls_insecure": True,
            "tls_ca_bundle": None,
        }
    )
    ctx = settings.upstream_ssl_context()
    assert ctx.verify_mode == ssl.CERT_NONE
    assert ctx.check_hostname is False


def test_missing_client_cert_file_fails_fast(tmp_path):
    settings = Settings.model_validate(
        {
            "spec_source": "x",
            "upstream_base_url": "https://api.test",
            "tls_client_cert": str(tmp_path / "absent.pem"),
            "tls_client_key": None,
        }
    )
    with pytest.raises(ConfigurationError, match="client certificate"):
        settings.upstream_ssl_context()


@pytest.mark.asyncio
async def test_executor_wires_ssl_context(monkeypatch):
    captured: dict = {}
    real_client = httpx.AsyncClient

    def spy(**kwargs):
        captured.update(kwargs)
        return real_client(**kwargs)

    monkeypatch.setattr(httpx, "AsyncClient", spy)
    settings = Settings.model_validate(
        {
            "spec_source": "x",
            "upstream_base_url": "https://api.test",
            "tls_insecure": True,
            "tls_ca_bundle": None,
        }
    )
    executor = RestExecutor(settings)
    assert isinstance(captured["verify"], ssl.SSLContext)
    assert captured["verify"].verify_mode == ssl.CERT_NONE
    await executor.aclose()
