"""OpenAPI document ingestion and validation (Story 6.2).

Loads OpenAPI 3.x JSON or YAML from a file path or HTTP(S) URL — supplied via
``MCP_SPEC_SOURCE`` — and validates the document before it reaches the parser.
Any failure raises :class:`SpecLoadError` and aborts startup; the server never
exposes a partial tool surface from an invalid spec.
"""

from __future__ import annotations

import json
import logging
from pathlib import Path
from typing import Any

import httpx
import yaml
from openapi_spec_validator import validate as validate_openapi
from openapi_spec_validator.exceptions import OpenAPIError

from mcp_server.observability.errors import SpecLoadError

logger = logging.getLogger(__name__)

_MAX_SPEC_BYTES = 10 * 1024 * 1024  # 10 MiB guard against accidental huge files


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


async def load_spec(source: str, *, timeout: float = 30.0) -> dict[str, Any]:
    """Fetch and return the raw spec mapping from a file path or URL."""
    if source.startswith(("http://", "https://")):
        try:
            async with httpx.AsyncClient(
                timeout=timeout, follow_redirects=True
            ) as client:
                response = await client.get(source)
        except httpx.HTTPError as exc:
            raise SpecLoadError(
                f"Could not fetch spec from {source}: {exc.__class__.__name__}."
            ) from exc
        if response.status_code != 200:
            raise SpecLoadError(
                f"Spec URL {source} returned HTTP {response.status_code}."
            )
        content = response.content
    else:
        path = Path(source)
        try:
            content = path.read_bytes()
        except OSError as exc:
            raise SpecLoadError(f"Could not read spec file {source}.") from exc
    if len(content) > _MAX_SPEC_BYTES:
        raise SpecLoadError(f"Spec at {source} exceeds {_MAX_SPEC_BYTES} bytes.")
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


async def load_validated_spec(source: str, *, timeout: float = 30.0) -> dict[str, Any]:
    """Load + validate in one call. Raises SpecLoadError on any failure."""
    doc = await load_spec(source, timeout=timeout)
    return validate_spec(doc, source)
