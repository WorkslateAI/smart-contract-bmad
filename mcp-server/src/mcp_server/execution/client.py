"""Shared asynchronous HTTPX executor (Story 6.6).

One pooled ``httpx.AsyncClient`` with configurable timeouts and bounded
concurrency serves every generated tool. Retries apply only to safe methods
(GET/HEAD/OPTIONS) and to PUT/DELETE when the spec declares the operation
idempotent (``x-idempotent``); POST is never retried.

Non-2xx responses become :class:`UpstreamHttpError` with a truncated, sanitized
body excerpt. Transport failures become :class:`UpstreamTransportError`.
Responses are validated against the declared response schema (via
``jsonschema``); undeclared responses pass through — documented behavior.

Response bodies are read through a streamed byte ceiling — an oversized
response aborts rather than materializing in memory. Redirects are followed
manually, bounded, and never carry credentials across origins: a redirect
that changes scheme/host/port is rejected outright.
"""

from __future__ import annotations

import asyncio
import logging
from typing import Any

import httpx
import jsonschema

from mcp_server.config.settings import Settings, is_safe_method
from mcp_server.execution.request import PreparedRequest
from mcp_server.observability.errors import (
    ResponseValidationError,
    UpstreamHttpError,
    UpstreamTransportError,
)
from mcp_server.parsing.model import Operation

logger = logging.getLogger(__name__)

_BODY_EXCERPT_LIMIT = 300
_IDEMPOTENT_METHODS = {"PUT", "DELETE"}
_REDIRECT_STATUSES = {301, 302, 303, 307, 308}


def _sanitize_excerpt(body: bytes) -> str:
    """Bounded, whitespace-normalized body excerpt for error surfaces."""
    text = body[:_BODY_EXCERPT_LIMIT].decode("utf-8", errors="replace")
    return " ".join(text.split())


def _redact_excerpt(text: str, secret_values: list[str]) -> str:
    """Remove credential material reflected by a hostile upstream.

    A malicious upstream can echo injected credentials back in its error body;
    anything long enough to be a credential that was sent in the request is
    replaced before the excerpt reaches any client-facing or log surface.
    """
    for value in secret_values:
        if value and len(value) >= 6:
            text = text.replace(value, "[redacted]")
    return text


class RestExecutor:
    """Executes prepared requests against the upstream REST API."""

    def __init__(self, settings: Settings, client: httpx.AsyncClient | None = None) -> None:
        self._settings = settings
        self._owns_client = client is None
        timeout = httpx.Timeout(
            settings.request_timeout, connect=settings.connect_timeout
        )
        limits = httpx.Limits(
            max_connections=settings.max_connections,
            max_keepalive_connections=min(settings.max_connections, 20),
        )
        self._client = client or httpx.AsyncClient(
            base_url=settings.server_base_url,
            timeout=timeout,
            limits=limits,
            verify=settings.upstream_ssl_context(),
            follow_redirects=False,
        )
        self._semaphore = asyncio.Semaphore(settings.max_concurrent)

    @property
    def http_client(self) -> httpx.AsyncClient:
        return self._client

    async def aclose(self) -> None:
        if self._owns_client:
            await self._client.aclose()

    async def _read_capped(self, response: httpx.Response) -> bytes:
        """Stream the response body, aborting past the configured ceiling."""
        content_length = response.headers.get("content-length")
        if content_length is not None:
            try:
                if int(content_length) > self._settings.max_response_bytes:
                    raise UpstreamTransportError(
                        "Upstream response exceeds the configured byte ceiling."
                    )
            except ValueError:
                pass  # unparseable header → fall through to streamed counting
        chunks: list[bytes] = []
        total = 0
        async for chunk in response.aiter_bytes():
            total += len(chunk)
            if total > self._settings.max_response_bytes:
                raise UpstreamTransportError(
                    "Upstream response exceeds the configured byte ceiling."
                )
            chunks.append(chunk)
        return b"".join(chunks)

    @staticmethod
    def _same_origin(a: httpx.URL, b: httpx.URL) -> bool:
        """Origin equality: scheme + host + effective port."""
        return (a.scheme, a.host, a.port) == (b.scheme, b.host, b.port)

    async def _request(self, request: PreparedRequest) -> httpx.Response:
        """Send with a bounded, credential-safe redirect loop.

        Redirects stay same-origin only — a hop to a different scheme/host/port
        is rejected rather than forwarding injected Authorization/Cookie
        headers to a new origin.
        """
        url: str | httpx.URL = request.path
        method = request.method
        kwargs = self._build(request)
        for _ in range(self._settings.upstream_max_redirects + 1):
            wire = self._client.build_request(method, url, **kwargs)
            response = await self._client.send(wire, stream=True)
            if response.status_code not in _REDIRECT_STATUSES:
                try:
                    body = await self._read_capped(response)
                finally:
                    await response.aclose()
                return httpx.Response(
                    response.status_code,
                    headers=response.headers,
                    content=body,
                    request=wire,
                )
            location = response.headers.get("location")
            await response.aclose()
            if not location:
                raise UpstreamTransportError(
                    "Upstream returned a redirect without a Location header."
                )
            target = wire.url.join(location)
            if not self._same_origin(wire.url, target):
                raise UpstreamTransportError(
                    "Upstream redirect crossed origins — refused."
                )
            if response.status_code == 303 and method not in ("GET", "HEAD"):
                method = "GET"
                kwargs = {"params": request.params, "headers": request.headers,
                          "cookies": request.cookies}
            url = target
        raise UpstreamTransportError("Upstream redirect limit exceeded.")

    def _retryable(self, operation: Operation) -> bool:
        if is_safe_method(operation.method):
            return True
        return operation.method in _IDEMPOTENT_METHODS and operation.idempotent

    def _attempts(self, operation: Operation) -> int:
        return 1 + (self._settings.retry_attempts if self._retryable(operation) else 0)

    def _build(self, request: PreparedRequest) -> dict[str, Any]:
        kwargs: dict[str, Any] = {
            "params": request.params,
            "headers": request.headers,
            "cookies": request.cookies,
        }
        if request.has_body:
            if request.form_body is not None:
                # httpx encodes dict data as form-urlencoded; for multipart the
                # caller declares that media type and we pass it through files.
                if request.headers.get("Content-Type") == "multipart/form-data":
                    request.headers.pop("Content-Type")  # httpx sets the boundary
                    kwargs["data"] = request.form_body
                else:
                    kwargs["data"] = request.form_body
            else:
                kwargs["json"] = request.json_body
        return kwargs

    def _validate_response(self, operation: Operation, response: httpx.Response) -> None:
        """Validate the response body against the declared schema, if any."""
        info = operation.responses.get(str(response.status_code)) or operation.responses.get(
            "default"
        )
        if info is None:
            return  # undeclared → pass through (documented)
        schema = info.media_types.get("application/json")
        if not schema:
            return
        try:
            payload = response.json()
        except ValueError:
            return  # non-JSON body for a declared JSON schema → pass through
        try:
            jsonschema.validate(payload, schema)
        except jsonschema.ValidationError as exc:
            raise ResponseValidationError(
                f"Response from {operation.method} {operation.path} failed "
                "schema validation."
            ) from exc

    async def execute(
        self, operation: Operation, request: PreparedRequest
    ) -> tuple[int, Any]:
        """Send the prepared request; return ``(status, parsed_body)``.

        Raises typed framework errors — never raw httpx/decoder exceptions.
        """
        attempts = self._attempts(operation)
        last_error: UpstreamTransportError | None = None
        async with self._semaphore:
            for attempt in range(1, attempts + 1):
                try:
                    response = await self._request(request)
                except httpx.TimeoutException as exc:
                    last_error = UpstreamTransportError(
                        f"Upstream request timed out ({request.method} {request.path})."
                    )
                    last_error.__cause__ = exc
                except httpx.HTTPError as exc:
                    last_error = UpstreamTransportError(
                        f"Upstream transport failure ({request.method} {request.path})."
                    )
                    last_error.__cause__ = exc
                else:
                    if response.status_code >= 500 and attempt < attempts:
                        await asyncio.sleep(
                            self._settings.retry_backoff * (2 ** (attempt - 1))
                        )
                        continue
                    if not response.is_success:
                        raise UpstreamHttpError(
                            response.status_code,
                            _redact_excerpt(
                                _sanitize_excerpt(response.content),
                                [str(v) for v in request.headers.values()],
                            ),
                        )
                    self._validate_response(operation, response)
                    try:
                        return response.status_code, response.json()
                    except ValueError:
                        return response.status_code, response.text
                if attempt < attempts:
                    await asyncio.sleep(
                        self._settings.retry_backoff * (2 ** (attempt - 1))
                    )
            raise last_error or UpstreamTransportError("Upstream request failed.")
