"""Shared asynchronous HTTPX executor (Story 6.6).

One pooled ``httpx.AsyncClient`` with configurable timeouts and bounded
concurrency serves every generated tool. Retries apply only to safe methods
(GET/HEAD/OPTIONS) and to PUT/DELETE when the spec declares the operation
idempotent (``x-idempotent``); POST is never retried.

Non-2xx responses become :class:`UpstreamHttpError` with a truncated, sanitized
body excerpt. Transport failures become :class:`UpstreamTransportError`.
Responses are validated against the declared response schema (via
``jsonschema``); undeclared responses pass through — documented behavior.
"""

from __future__ import annotations

import asyncio
import logging
from typing import Any

import httpx
import jsonschema

from mcp_server.config.settings import Settings, is_safe_method
from mcp_server.observability.errors import (
    ResponseValidationError,
    UpstreamHttpError,
    UpstreamTransportError,
)
from mcp_server.parsing.model import Operation
from mcp_server.execution.request import PreparedRequest

logger = logging.getLogger(__name__)

_BODY_EXCERPT_LIMIT = 300
_IDEMPOTENT_METHODS = {"PUT", "DELETE"}


def _sanitize_excerpt(body: bytes) -> str:
    """Bounded, whitespace-normalized body excerpt for error surfaces."""
    text = body[:_BODY_EXCERPT_LIMIT].decode("utf-8", errors="replace")
    return " ".join(text.split())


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
            follow_redirects=True,
        )
        self._semaphore = asyncio.Semaphore(settings.max_concurrent)

    @property
    def http_client(self) -> httpx.AsyncClient:
        return self._client

    async def aclose(self) -> None:
        if self._owns_client:
            await self._client.aclose()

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
                    response = await self._client.request(
                        request.method, request.path, **self._build(request)
                    )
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
                            response.status_code, _sanitize_excerpt(response.content)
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
