# Story 8.8 — Secure configuration warnings and strict mode

**Status:** Done ? config/settings.py security_warnings() emits structured insecure_config warnings for all five insecure combinations and enforce_security_policy() refuses boot under MCP_SECURITY_STRICT; verified in the settings code directly. Verified 2026-12.

**Story Points:** 3

As a platform engineer,
I want startup to warn loudly on insecure configuration combinations — and fail outright under `MCP_SECURITY_STRICT=true`,
so that production deployments cannot silently run with `MCP_TLS_INSECURE`, plaintext upstreams, unauthenticated listeners, or confirmation-gated tools with no token configured.

## Acceptance Criteria

- Startup emits a structured warning (`event: insecure_config`) for each of: `MCP_TLS_INSECURE=true`, `http://` upstream base URL, `http://` spec source (without the Story 8.2 opt-in), `0.0.0.0` bind with inbound auth disabled, and `default_write=allow` in the authz policy.
- `MCP_SECURITY_STRICT=true` converts every warning above into a startup `ConfigurationError` — the server refuses to boot.
- If the parsed spec or authz policy yields any `confirm`-gated operation while `MCP_CONFIRMATION_TOKEN` is unset, startup fails with `ConfigurationError` (currently discovered only at call time).
- `.env` handling and `extra="ignore"` (misspelled `MCP_*` vars silently ignored) are documented in the ops guide with a recommendation to prefer env over `.env` in production.
- Tests cover: each warning fires in non-strict mode, each fails in strict mode, gated-without-token fails at startup, and clean configs boot quietly.

## Dependencies

- Stories 8.2, 8.6, and 8.7 (strict mode consumes the flags and auth surfaces they introduce).

## References

- Epic — [OWASP Security Hardening — Dynamic MCP Server](../../epics/epic-08-OWASP-Security.md), §2.6 Secure Configuration, AC-06; A05 Security Misconfiguration, A04 Insecure Design
