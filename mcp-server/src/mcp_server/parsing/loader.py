"""OpenAPI document ingestion and validation.

Loads OpenAPI 3.x JSON or YAML from a file path or HTTP(S) URL — supplied via
``MCP_SPEC_SOURCE`` — and validates the document before it reaches the parser.
Any failure raises :class:`SpecLoadError` and aborts startup; the server never
exposes a partial tool surface from an invalid spec.

Remote fetches run under an egress policy (:class:`SpecFetchPolicy`): HTTPS is
required unless explicitly opted out, an optional host allowlist applies,
private/loopback/reserved addresses resolved after DNS are blocked on every
redirect hop, redirects are bounded, the body-size cap is enforced while
streaming, and an optional SHA-256 pin verifies document integrity.
"""

from __future__ import annotations

import hashlib
import ipaddress
import json
import logging
import socket
import ssl
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any
from urllib.parse import urljoin, urlparse

import anyio
import httpx
import yaml
from openapi_spec_validator import validate as validate_openapi
from openapi_spec_validator.exceptions import OpenAPIError

from mcp_server.observability.errors import SpecLoadError

logger = logging.getLogger(__name__)

_DEFAULT_MAX_SPEC_BYTES = 10 * 1024 * 1024  # 10 MiB
_REDIRECT_STATUSES = {301, 302, 303, 307, 308}


@dataclass(frozen=True)
class SpecFetchPolicy:
    """Egress policy for remote spec fetches.

    ``allowed_hosts`` empty means any public host is permitted.
    ``block_private_ips`` rejects loopback/private/link-local/reserved/
    multicast/unspecified addresses after DNS resolution on every hop.
    ``sha256`` pins the fetched document (hex digest, case-insensitive).
    """

    allowed_hosts: frozenset[str] = field(default_factory=frozenset)
    block_private_ips: bool = True
    allow_insecure_http: bool = False
    max_bytes: int = _DEFAULT_MAX_SPEC_BYTES
    sha256: str | None = None
    max_redirects: int = 3


def _deny(reason: str) -> SpecLoadError:
    """Log a structured denial and return the typed error."""
    logger.warning(
        "spec fetch denied", extra={"event": "spec_fetch_denied", "reason": reason}
    )
    return SpecLoadError(f"Spec fetch denied: {reason}.")


def _resolve_ips(host: str) -> list[str]:
    """Resolve a hostname to IP strings (monkeypatchable in tests)."""
    return sorted({str(info[4][0]) for info in socket.getaddrinfo(host, None)})


def _is_blocked_ip(ip: str) -> bool:
    try:
        addr = ipaddress.ip_address(ip)
    except ValueError:
        return True
    return (
        addr.is_private
        or addr.is_loopback
        or addr.is_link_local
        or addr.is_reserved
        or addr.is_multicast
        or addr.is_unspecified
    )


def _check_url_allowed(url: str, policy: SpecFetchPolicy) -> None:
    """Raise :class:`SpecLoadError` if ``url`` violates the egress policy."""
    parsed = urlparse(url)
    if parsed.scheme not in ("http", "https"):
        raise _deny("only http(s) spec sources are supported")
    if parsed.scheme == "http" and not policy.allow_insecure_http:
        raise _deny("http spec sources require an explicit insecure opt-in")
    host = (parsed.hostname or "").lower()
    if not host:
        raise _deny("spec URL has no host")
    if policy.allowed_hosts and host not in policy.allowed_hosts:
        raise _deny("spec host is not in the allowlist")
    if policy.block_private_ips:
        try:
            ips = _resolve_ips(host)
        except OSError:
            raise _deny("spec host does not resolve") from None
        if not ips or any(_is_blocked_ip(ip) for ip in ips):
            raise _deny("spec host resolves to a non-public address")


async def _read_capped(response: httpx.Response, max_bytes: int, source: str) -> bytes:
    """Read a streamed response body, aborting once the cap is exceeded."""
    content_length = response.headers.get("content-length")
    if content_length is not None:
        try:
            if int(content_length) > max_bytes:
                raise SpecLoadError(f"Spec at {source} exceeds {max_bytes} bytes.")
        except ValueError:
            pass  # unparseable Content-Length → fall through to streaming count
    chunks: list[bytes] = []
    total = 0
    async for chunk in response.aiter_bytes():
        total += len(chunk)
        if total > max_bytes:
            raise SpecLoadError(f"Spec at {source} exceeds {max_bytes} bytes.")
        chunks.append(chunk)
    return b"".join(chunks)


# ASYNC109: the timeout parameter is intentional — spec fetching is bounded I/O
# whose deadline callers must control; cancellation-scope-only timeouts would
# remove that control from embedders of this library function.
async def _fetch_remote(  # noqa: ASYNC109
    source: str,
    timeout: float,
    policy: SpecFetchPolicy,
    ssl_context: ssl.SSLContext | None = None,
) -> bytes:
    """Fetch a remote spec under the egress policy with a bounded redirect loop.

    ``ssl_context`` carries the same trust/mTLS configuration as upstream
    calls: without it the fetch cannot present a client certificate to
    endpoints requiring client-auth, nor trust private-CA server certificates.
    """
    url = source
    async with httpx.AsyncClient(
        timeout=timeout,
        follow_redirects=False,
        verify=ssl_context if ssl_context is not None else True,
    ) as client:
        for _ in range(policy.max_redirects + 1):
            _check_url_allowed(url, policy)
            try:
                response = await client.send(
                    client.build_request("GET", url), stream=True
                )
            except httpx.HTTPError as exc:
                raise SpecLoadError(
                    f"Could not fetch spec from {source}: {exc.__class__.__name__}."
                ) from exc
            try:
                if response.status_code in _REDIRECT_STATUSES:
                    location = response.headers.get("location")
                    if not location:
                        raise SpecLoadError(
                            f"Spec URL {source} returned HTTP {response.status_code} "
                            "without a Location header."
                        )
                    url = urljoin(url, location)
                    continue
                if response.status_code != 200:
                    raise SpecLoadError(
                        f"Spec URL {source} returned HTTP {response.status_code}."
                    )
                return await _read_capped(response, policy.max_bytes, source)
            finally:
                await response.aclose()
    raise SpecLoadError(f"Spec URL {source} exceeded {policy.max_redirects} redirects.")


def _verify_sha256(content: bytes, expected: str, source: str) -> None:
    digest = hashlib.sha256(content).hexdigest()
    if digest.lower() != expected.strip().lower():
        raise SpecLoadError(f"Spec at {source} failed SHA-256 integrity check.")


def _parse_document(content: bytes, source: str) -> dict[str, Any]:
    """Parse raw bytes as JSON first, then YAML. Reject anything else."""
    text = content.decode("utf-8", errors="replace")
    try:
        data = json.loads(text)
    except json.JSONDecodeError:
        try:
            data = yaml.safe_load(text)
        except yaml.YAMLError as exc:
            raise SpecLoadError(
                f"Spec at {source} is neither valid JSON nor valid YAML."
            ) from exc
    if not isinstance(data, dict):
        raise SpecLoadError(f"Spec at {source} is not an OpenAPI object document.")
    return data


def _check_openapi_version(doc: dict[str, Any], source: str) -> None:
    if "swagger" in doc:
        raise SpecLoadError(
            f"Spec at {source} is Swagger {doc.get('swagger')!r}; "
            "OpenAPI 3.x is required."
        )
    version = doc.get("openapi")
    if not isinstance(version, str) or not version.startswith("3."):
        raise SpecLoadError(
            f"Spec at {source} is not an OpenAPI 3.x document "
            f"(openapi={version!r})."
        )


async def load_spec(
    source: str,
    *,
    timeout: float = 30.0,  # noqa: ASYNC109 — caller-controlled bounded I/O, see _fetch_remote
    policy: SpecFetchPolicy | None = None,
    ssl_context: ssl.SSLContext | None = None,
) -> dict[str, Any]:
    """Fetch and return the raw spec mapping from a file path or URL."""
    effective = policy or SpecFetchPolicy()
    if source.startswith(("http://", "https://")):
        content = await _fetch_remote(source, timeout, effective, ssl_context)
    else:
        path = Path(source)
        try:
            content = await anyio.to_thread.run_sync(path.read_bytes)
        except OSError as exc:
            raise SpecLoadError(f"Could not read spec file {source}.") from exc
        if len(content) > effective.max_bytes:
            raise SpecLoadError(f"Spec at {source} exceeds {effective.max_bytes} bytes.")
    if effective.sha256:
        _verify_sha256(content, effective.sha256, source)
    return _parse_document(content, source)


def validate_spec(doc: dict[str, Any], source: str) -> dict[str, Any]:
    """Validate the parsed document as OpenAPI 3.x.

    Returns the document unchanged on success.
    """
    _check_openapi_version(doc, source)
    try:
        validate_openapi(doc)
    except OpenAPIError as exc:
        raise SpecLoadError(
            f"Spec at {source} failed OpenAPI validation: {exc}."
        ) from exc
    except Exception as exc:  # library may raise jsonschema errors directly
        raise SpecLoadError(
            f"Spec at {source} failed OpenAPI validation: {exc}."
        ) from exc
    return doc


async def load_validated_spec(
    source: str,
    *,
    timeout: float = 30.0,  # noqa: ASYNC109 — caller-controlled bounded I/O, see _fetch_remote
    policy: SpecFetchPolicy | None = None,
    ssl_context: ssl.SSLContext | None = None,
) -> dict[str, Any]:
    """Load + validate in one call. Raises SpecLoadError on any failure."""
    doc = await load_spec(
        source, timeout=timeout, policy=policy, ssl_context=ssl_context
    )
    return validate_spec(doc, source)
