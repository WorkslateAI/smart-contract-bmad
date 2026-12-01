"""Upstream authentication strategies (Story 6.7).

Maps ``components/securitySchemes`` to runtime strategies that inject
credentials into outbound requests. All credential material comes from
:mod:`mcp_server.security.credentials` — environment variables or mounted
secret files, never hardcoded.

Supported strategies:
- ``apiKey`` in header/query/cookie
- ``http`` bearer (JWT passthrough or configured token)
- ``oauth2`` client-credentials with cached token + refresh
"""

from __future__ import annotations

import asyncio
import logging
import os
import time
from typing import Any, Protocol
from urllib.parse import urlparse

import httpx
from fastmcp.server.dependencies import get_http_headers
from pydantic import SecretStr

from mcp_server.observability.errors import UpstreamAuthError
from mcp_server.parsing.model import Operation, ParsedApi, SecuritySchemeInfo
from mcp_server.security.credentials import (
    env_key_for_scheme,
    require_secret,
    resolve_secret,
)

logger = logging.getLogger(__name__)


class PreparedAuth(Protocol):
    """Anything that can authenticate a prepared request dict."""

    def apply(self, request: dict[str, Any]) -> dict[str, Any]: ...


class _NoAuth:
    def apply(self, request: dict[str, Any]) -> dict[str, Any]:
        return request


class ApiKeyAuth:
    """Injects an API key into header, query, or cookie per the scheme."""

    def __init__(self, key_name: str, location: str, value: SecretStr) -> None:
        self._key_name = key_name
        self._location = location
        self._value = value

    def apply(self, request: dict[str, Any]) -> dict[str, Any]:
        secret = self._value.get_secret_value()
        if self._location == "header":
            request["headers"][self._key_name] = secret
        elif self._location == "query":
            request["params"].append((self._key_name, secret))
        elif self._location == "cookie":
            request["cookies"][self._key_name] = secret
        return request


class Bearer:
    """Injects ``Authorization: Bearer <token>`` from config or passthrough.

    The credential env var may carry either a bare token or the full header
    payload (``Bearer <token>``). An already scheme-prefixed value is used
    verbatim — it must not be wrapped in a second ``Bearer`` prefix.
    """

    def __init__(self, token: SecretStr) -> None:
        self._token = token

    def apply(self, request: dict[str, Any]) -> dict[str, Any]:
        value = self._token.get_secret_value()
        if not value.lower().startswith("bearer "):
            value = f"Bearer {value}"
        request["headers"]["Authorization"] = value
        return request


class BearerPassthroughAuth:
    """Forwards the inbound request's ``Authorization`` header upstream.

    Enabled via ``MCP_BEARER_PASSTHROUGH``: the bearer token the MCP client
    presented on the incoming HTTP request is replayed on the upstream call,
    so each caller's own credential — not a shared static token — reaches the
    API. The env credential serves only as an optional fallback for contexts
    with no inbound header (stdio transport, local development).
    """

    def __init__(self, scheme_name: str, fallback: SecretStr | None = None) -> None:
        self._scheme_name = scheme_name
        self._fallback = fallback

    def apply(self, request: dict[str, Any]) -> dict[str, Any]:
        # get_http_headers() strips credential headers (authorization, cookie)
        # by default — include={"authorization"} is required or the inbound
        # bearer token never reaches us. Returns {} outside an active HTTP
        # request (e.g. stdio transport).
        value = get_http_headers(include={"authorization"}).get("authorization")
        if not value and self._fallback is not None:
            value = self._fallback.get_secret_value()
        if not value:
            raise UpstreamAuthError(
                f"Missing bearer token for {self._scheme_name!r}: the MCP client "
                "must send an Authorization header."
            )
        if not value.lower().startswith("bearer "):
            value = f"Bearer {value}"
        request["headers"]["Authorization"] = value
        return request


class VerbatimAuth:
    """Injects the configured Authorization value unchanged.

    Used for HTTP basic: the credential env var carries the full header
    payload (``Basic <base64(client:secret)>``), which must not be wrapped
    in a ``Bearer`` prefix.
    """

    def __init__(self, value: SecretStr) -> None:
        self._value = value

    def apply(self, request: dict[str, Any]) -> dict[str, Any]:
        request["headers"]["Authorization"] = self._value.get_secret_value()
        return request


class OAuth2ClientCredentials:
    """Client-credentials flow with token caching and single-flight refresh.

    Concurrent tool calls share one token lifecycle — the asyncio lock ensures
    only one token request is in flight; others await the same result.
    """

    _EXPIRY_SKEW = 30.0  # refresh this many seconds early

    def __init__(
        self,
        token_url: str,
        client_id: str,
        client_secret: SecretStr,
        scopes: tuple[str, ...] = (),
        *,
        http_client: httpx.AsyncClient,
    ) -> None:
        self._token_url = token_url
        self._client_id = client_id
        self._client_secret = client_secret
        self._scopes = scopes
        self._client = http_client
        self._lock = asyncio.Lock()
        self._cached_token: SecretStr | None = None
        self._expires_at = 0.0

    async def _fetch_token(self) -> str:
        data: dict[str, str] = {
            "grant_type": "client_credentials",
            "client_id": self._client_id,
            "client_secret": self._client_secret.get_secret_value(),
        }
        if self._scopes:
            data["scope"] = " ".join(self._scopes)
        try:
            response = await self._client.post(
                self._token_url,
                data=data,
                headers={"Content-Type": "application/x-www-form-urlencoded"},
            )
        except httpx.HTTPError as exc:
            raise UpstreamAuthError("OAuth2 token endpoint is unreachable.") from exc
        if response.status_code != 200:
            raise UpstreamAuthError(
                f"OAuth2 token request failed with status {response.status_code}."
            )
        try:
            payload = response.json()
            token = payload["access_token"]
            expires_in = float(payload.get("expires_in", 3600))
        except (ValueError, KeyError, TypeError) as exc:
            raise UpstreamAuthError("OAuth2 token response was malformed.") from exc
        self._cached_token = SecretStr(str(token))
        self._expires_at = time.monotonic() + expires_in - self._EXPIRY_SKEW
        return self._cached_token.get_secret_value()

    async def token(self) -> str:
        """Return a valid access token, refreshing on expiry (single flight)."""
        if self._cached_token and time.monotonic() < self._expires_at:
            return self._cached_token.get_secret_value()
        async with self._lock:
            # Re-check inside the lock — another call may have refreshed.
            if self._cached_token and time.monotonic() < self._expires_at:
                return self._cached_token.get_secret_value()
            return await self._fetch_token()


class _OAuth2RequestAuth:
    """PreparedAuth wrapper that resolves the token lazily per request."""

    def __init__(self, provider: OAuth2ClientCredentials) -> None:
        self._provider = provider

    def apply(self, request: dict[str, Any]) -> dict[str, Any]:
        # Token resolution is async; the executor awaits token() before apply.
        cached = self._provider._cached_token
        if cached is None:
            raise UpstreamAuthError("OAuth2 access token is unavailable.")
        request["headers"]["Authorization"] = (
            f"Bearer {cached.get_secret_value()}"
        )
        return request


class AuthRegistry:
    """Resolves per-operation security requirements to a strategy (Story 6.7).

    An operation with no requirements is callable without credentials. An
    operation listing alternatives uses the first alternative whose schemes can
    all be satisfied; if none can, the call fails fast with a generic
    :class:`UpstreamAuthError` — the operation is never invoked unauthenticated.
    """

    def __init__(
        self,
        api: ParsedApi,
        *,
        bearer_passthrough: bool = False,
        http_client: httpx.AsyncClient | None = None,
        allowed_token_hosts: frozenset[str] = frozenset(),
    ) -> None:
        self._api = api
        self._bearer_passthrough = bearer_passthrough
        self._http_client = http_client
        self._allowed_token_hosts = allowed_token_hosts
        self._oauth2_providers: dict[str, OAuth2ClientCredentials] = {}

    def _check_token_url(self, url: str, *, enforce_hosts: bool) -> None:
        """Validate a resolved token endpoint: HTTPS always, allowlist for spec URLs."""
        parsed = urlparse(url)
        if parsed.scheme != "https":
            raise UpstreamAuthError(
                "OAuth2 token endpoint must use https."
            )
        host = (parsed.hostname or "").lower()
        if enforce_hosts and self._allowed_token_hosts and host not in self._allowed_token_hosts:
            raise UpstreamAuthError(
                "OAuth2 token endpoint is not in the allowed hosts list."
            )

    def _build_strategy(
        self, scheme: SecuritySchemeInfo, scopes: list[str]
    ) -> PreparedAuth | OAuth2ClientCredentials:
        prefix = scheme.name
        if scheme.type == "apiKey":
            value = require_secret(
                env_key_for_scheme(prefix, "API_KEY"), context=f"apiKey scheme {prefix!r}"
            )
            location = scheme.api_key_in or "header"
            if location not in ("header", "query", "cookie"):
                raise UpstreamAuthError(
                    f"apiKey scheme {prefix!r} has unsupported location."
                )
            return ApiKeyAuth(scheme.api_key_name, location, value)

        if scheme.type == "http" and scheme.http_scheme.lower() == "bearer":
            env_key = env_key_for_scheme(prefix, "TOKEN")
            if self._bearer_passthrough:
                # Dynamic passthrough: the caller's Authorization header is the
                # credential source; the env var is an optional fallback only.
                return BearerPassthroughAuth(prefix, resolve_secret(env_key))
            token = require_secret(env_key, context=f"bearer scheme {prefix!r}")
            return Bearer(token)

        if scheme.type == "http" and scheme.http_scheme.lower() == "basic":
            # Basic auth: reuse the token env var as a pre-encoded credential.
            token = require_secret(
                env_key_for_scheme(prefix, "TOKEN"), context=f"basic scheme {prefix!r}"
            )
            return VerbatimAuth(token)  # caller configures "Basic ..." verbatim

        if scheme.type == "oauth2":
            provider = self._oauth2_providers.get(scheme.name)
            if provider is None:
                if self._http_client is None:
                    raise UpstreamAuthError("OAuth2 requires an HTTP client.")
                override = os.environ.get(
                    env_key_for_scheme(prefix, "TOKEN_URL")
                )
                token_url = override or scheme.token_url
                if not token_url:
                    raise UpstreamAuthError(
                        f"OAuth2 scheme {prefix!r} has no token URL."
                    )
                # Spec-supplied URLs get the allowlist; env overrides are
                # operator-trusted but still must be HTTPS.
                self._check_token_url(token_url, enforce_hosts=override is None)
                client_id_secret = require_secret(
                    env_key_for_scheme(prefix, "CLIENT_ID"),
                    context=f"oauth2 scheme {prefix!r}",
                )
                client_secret = require_secret(
                    env_key_for_scheme(prefix, "CLIENT_SECRET"),
                    context=f"oauth2 scheme {prefix!r}",
                )
                provider = OAuth2ClientCredentials(
                    token_url,
                    client_id_secret.get_secret_value(),
                    client_secret,
                    tuple(scopes),
                    http_client=self._http_client,
                )
                self._oauth2_providers[scheme.name] = provider
            return provider

        raise UpstreamAuthError(
            f"Security scheme {prefix!r} has unsupported type {scheme.type!r}."
        )

    def strategies_for(self, operation: Operation) -> list[PreparedAuth]:
        """Return the credential-injecting strategies for one operation.

        Empty list → unauthenticated operation. Raises UpstreamAuthError when
        required credentials are unavailable (fail fast, never unauthenticated).
        """
        if not operation.security:
            return []
        # Empty requirement object {} means "optional / no auth".
        if all(not req.schemes for req in operation.security):
            return []

        last_error: UpstreamAuthError | None = None
        for requirement in operation.security:
            strategies: list[PreparedAuth] = []
            try:
                for scheme_name, scopes in requirement.schemes.items():
                    scheme = self._api.security_schemes.get(scheme_name)
                    if scheme is None:
                        raise UpstreamAuthError(
                            f"Security scheme {scheme_name!r} is not defined."
                        )
                    built = self._build_strategy(scheme, scopes)
                    if isinstance(built, OAuth2ClientCredentials):
                        strategies.append(_OAuth2RequestAuth(built))
                    else:
                        strategies.append(built)
                return strategies
            except UpstreamAuthError as exc:
                last_error = exc
                continue  # try the next alternative
        raise last_error or UpstreamAuthError(
            f"No satisfiable security requirement for {operation.name}."
        )

    async def prepare(self, operation: Operation, request: dict[str, Any]) -> dict[str, Any]:
        """Apply the operation's auth strategies to a prepared request dict."""
        strategies = self.strategies_for(operation)
        for strategy in strategies:
            if isinstance(strategy, _OAuth2RequestAuth):
                await strategy._provider.token()
            request = strategy.apply(request)
        return request
