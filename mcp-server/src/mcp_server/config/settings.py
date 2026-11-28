"""Externalized server configuration (Stories 6.1, 6.6, 6.11, 6.12).

Everything deployment-specific arrives through environment variables prefixed
``MCP_`` or a ``.env`` file. No API paths, hostnames, or credentials are
hardcoded anywhere in the module.
"""

from __future__ import annotations

import json
import ssl
from typing import Literal

from pydantic import Field, SecretStr, field_validator, model_validator
from pydantic_settings import BaseSettings, SettingsConfigDict

from mcp_server.observability.errors import ConfigurationError

_SAFE_METHODS = {"GET", "HEAD", "OPTIONS"}


class AuthzRule:
    """Single authorization policy rule (parsed from ``MCP_AUTHZ_POLICY``)."""

    def __init__(self, raw: dict[str, object]) -> None:
        action = raw.get("action")
        if action not in ("allow", "deny", "confirm"):
            raise ConfigurationError(f"Invalid authz rule action: {action!r}")
        self.action: str = action  # type: ignore[assignment]
        methods = raw.get("methods", [])
        self.methods: set[str] = {str(m).upper() for m in methods}  # type: ignore[union-attr]
        self.paths: list[str] = [str(p) for p in raw.get("paths", [])]  # type: ignore[union-attr]
        self.tags: set[str] = {str(t) for t in raw.get("tags", [])}  # type: ignore[union-attr]


class AuthzPolicy:
    """Declarative authorization policy (Story 6.8).

    ``default_write`` controls non-safe methods unmatched by rules — ``deny``
    is the secure default. Rules match on HTTP method sets, glob-style path
    patterns, and operation tags.
    """

    def __init__(self, raw: dict[str, object]) -> None:
        default_write = raw.get("default_write", "deny")
        if default_write not in ("deny", "allow", "confirm"):
            raise ConfigurationError(
                f"Invalid authz default_write: {default_write!r}"
            )
        self.default_write: str = default_write  # type: ignore[assignment]
        rules = raw.get("rules", [])
        if not isinstance(rules, list):
            raise ConfigurationError("authz 'rules' must be a list")
        self.rules: list[AuthzRule] = [AuthzRule(r) for r in rules]  # type: ignore[arg-type]


class Settings(BaseSettings):
    """Runtime configuration resolved from ``MCP_*`` environment variables."""

    model_config = SettingsConfigDict(
        env_prefix="MCP_",
        env_file=".env",
        env_file_encoding="utf-8",
        extra="ignore",
    )

    # --- spec ingestion (Story 6.2) ---
    spec_source: str = Field(description="File path or http(s) URL of the OpenAPI document")
    upstream_base_url: str = Field(description="Base URL of the target REST API")
    spec_fetch_timeout: float = 30.0

    # --- spec fetch egress policy ---
    spec_allow_insecure_http: bool = False
    spec_allowed_hosts: str = ""  # comma-separated; empty = any public host
    spec_block_private_ips: bool = True
    spec_max_bytes: int = 10 * 1024 * 1024
    spec_sha256: str | None = None
    spec_max_redirects: int = 3

    # --- parser / model-generation bounds ---
    spec_max_ref_depth: int = 32
    spec_max_resolved_nodes: int = 50_000
    spec_max_doc_depth: int = 64
    spec_max_operations: int = 500
    spec_max_enum_values: int = 256
    spec_max_string_length: int = 1_000_000
    spec_max_items: int = 10_000
    spec_max_properties: int = 1_000

    # --- transport selection (Story 6.11) ---
    transport: Literal["stdio", "http"] = "stdio"
    http_host: str = "0.0.0.0"  # noqa: S104 - documented default, override in deployment
    http_port: int = 8090
    http_path: str = "/mcp"

    # --- upstream HTTP client (Story 6.6) ---
    request_timeout: float = 30.0
    connect_timeout: float = 10.0
    max_connections: int = 100
    max_concurrent: int = 50
    retry_attempts: int = 2
    retry_backoff: float = 0.5
    max_response_bytes: int = 8 * 1024 * 1024
    max_request_bytes: int = 8 * 1024 * 1024
    upstream_max_redirects: int = 5

    # --- upstream TLS / mTLS ---
    tls_ca_bundle: str | None = None
    tls_insecure: bool = False
    tls_client_cert: str | None = None
    tls_client_key: str | None = None
    tls_client_key_password: SecretStr | None = None

    # --- upstream auth (Story 6.7) ---
    bearer_passthrough: bool = False
    oauth2_allowed_token_hosts: str = ""  # comma-separated; empty = any https host

    # --- inbound MCP client authentication ---
    require_inbound_auth: bool = False
    inbound_token: SecretStr | None = None
    metrics_public: bool = False

    # --- authorization policy + confirmation token (Story 6.8) ---
    authz_policy: AuthzPolicy = Field(default_factory=lambda: AuthzPolicy({}))
    confirmation_token: SecretStr | None = None

    # --- observability (Story 6.9) ---
    log_json: bool = True
    log_level: str = "INFO"
    otel_enabled: bool = False

    # --- hardening switches ---
    security_strict: bool = False
    sanitize_external_urls: bool = False

    @field_validator("authz_policy", mode="before")
    @classmethod
    def _parse_authz_policy(cls, value: object) -> object:
        if isinstance(value, str):
            try:
                return AuthzPolicy(json.loads(value))
            except json.JSONDecodeError as exc:
                raise ConfigurationError(
                    "MCP_AUTHZ_POLICY is not valid JSON"
                ) from exc
        if isinstance(value, dict):
            return AuthzPolicy(value)
        return value

    @model_validator(mode="after")
    def _check_tls(self) -> Settings:
        if self.tls_client_key is not None and self.tls_client_cert is None:
            raise ConfigurationError(
                "MCP_TLS_CLIENT_KEY requires MCP_TLS_CLIENT_CERT"
            )
        if self.tls_insecure and self.tls_ca_bundle:
            raise ConfigurationError(
                "MCP_TLS_INSECURE and MCP_TLS_CA_BUNDLE are mutually exclusive"
            )
        if self.require_inbound_auth and self.inbound_token is None:
            raise ConfigurationError(
                "MCP_REQUIRE_INBOUND_AUTH requires MCP_INBOUND_TOKEN"
            )
        return self

    @property
    def spec_allowed_host_set(self) -> frozenset[str]:
        """Normalized host allowlist for spec fetch (empty = any public host)."""
        return frozenset(
            h.strip().lower()
            for h in self.spec_allowed_hosts.split(",")
            if h.strip()
        )

    @property
    def oauth2_allowed_token_host_set(self) -> frozenset[str]:
        """Normalized host allowlist for OAuth2 token endpoints."""
        return frozenset(
            h.strip().lower()
            for h in self.oauth2_allowed_token_hosts.split(",")
            if h.strip()
        )

    def security_warnings(self) -> list[str]:
        """Insecure combinations that warn at startup (or fail under strict)."""
        warnings: list[str] = []
        if self.tls_insecure:
            warnings.append("MCP_TLS_INSECURE disables upstream certificate verification")
        if self.upstream_base_url.startswith("http://"):
            warnings.append("MCP_UPSTREAM_BASE_URL uses plaintext http")
        if self.spec_source.startswith(("http://", "https://")) and not self.spec_source.startswith("https://"):
            warnings.append("MCP_SPEC_SOURCE uses plaintext http")
        if (
            self.transport == "http"
            and not self.require_inbound_auth
            and self.http_host in ("0.0.0.0", "::")
        ):
            warnings.append(
                "HTTP transport bound to all interfaces without inbound authentication"
            )
        if self.authz_policy.default_write == "allow":
            warnings.append("authz default_write=allow permits all write operations")
        return warnings

    def enforce_security_policy(self) -> None:
        """Strict mode: any warning becomes a startup failure."""
        warnings = self.security_warnings()
        if self.security_strict and warnings:
            raise ConfigurationError(
                f"MCP_SECURITY_STRICT rejected configuration: {'; '.join(warnings)}"
            )

    @property
    def server_base_url(self) -> str:
        return self.upstream_base_url.rstrip("/")

    def upstream_ssl_context(self) -> ssl.SSLContext:
        """Client-side TLS context for upstream calls (mTLS, custom CA, or insecure dev)."""
        if self.tls_insecure:
            context = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
            context.check_hostname = False
            context.verify_mode = ssl.CERT_NONE
        else:
            try:
                context = ssl.create_default_context(cafile=self.tls_ca_bundle)
            except (OSError, ssl.SSLError) as exc:
                raise ConfigurationError(
                    "Invalid MCP_TLS_CA_BUNDLE file."
                ) from exc
        if self.tls_client_cert:
            password = (
                self.tls_client_key_password.get_secret_value()
                if self.tls_client_key_password
                else None
            )
            try:
                context.load_cert_chain(
                    self.tls_client_cert,
                    keyfile=self.tls_client_key,
                    password=password,
                )
            except (OSError, ssl.SSLError) as exc:
                raise ConfigurationError(
                    "Invalid upstream TLS client certificate/key material."
                ) from exc
        return context


def is_safe_method(method: str) -> bool:
    return method.upper() in _SAFE_METHODS
