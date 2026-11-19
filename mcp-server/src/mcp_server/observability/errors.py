"""Standardized exception taxonomy (Story 6.9).

Every failure inside the framework raises one of these typed errors. The tool
handler layer converts them into generic MCP error surfaces — credentials,
raw response bodies containing sensitive data, stack traces, and internal
configuration never leak to the caller.
"""

from __future__ import annotations


class McpServerError(Exception):
    """Base class for all framework errors.

    ``code`` is a stable machine-readable identifier included in the MCP error
    surface. ``message`` must be safe to return to MCP callers.
    """

    code = "internal_error"
    safe_message = "An internal error occurred."

    def __init__(self, message: str | None = None) -> None:
        super().__init__(message or self.safe_message)
        self.detail = message or self.safe_message

    def client_message(self) -> str:
        """Message safe to surface to MCP callers (includes the error code)."""
        return f"{self.code}: {self.detail}"


class SpecLoadError(McpServerError):
    """The OpenAPI document could not be fetched, parsed, or validated."""

    code = "spec_load_error"


class ConfigurationError(McpServerError):
    """Required externalized configuration is missing or invalid."""

    code = "configuration_error"


class ToolValidationError(McpServerError):
    """Caller-supplied tool arguments failed Pydantic validation."""

    code = "validation_error"


class UpstreamHttpError(McpServerError):
    """The upstream API returned a non-2xx response."""

    code = "upstream_http_error"

    def __init__(self, status: int, body_excerpt: str | None = None) -> None:
        self.status = status
        message = f"Upstream request failed with status {status}."
        if body_excerpt:
            message += f" Response excerpt: {body_excerpt}"
        super().__init__(message)


class UpstreamTransportError(McpServerError):
    """Timeout or connection failure reaching the upstream API."""

    code = "upstream_transport_error"


class ResponseValidationError(McpServerError):
    """An upstream response did not match its declared schema."""

    code = "response_validation_error"


class UpstreamAuthError(McpServerError):
    """A required upstream credential is missing or could not be acquired."""

    code = "authentication_error"


class AuthorizationDenied(McpServerError):
    """The authorization policy denied the operation."""

    code = "authorization_denied"

    def __init__(self, message: str | None = None) -> None:
        super().__init__(message or "Operation denied by authorization policy.")


def to_client_error(exc: BaseException) -> str:
    """Map any exception to a generic, sanitized MCP error surface string."""
    if isinstance(exc, McpServerError):
        return exc.client_message()
    return f"{McpServerError.code}: {McpServerError.safe_message}"
