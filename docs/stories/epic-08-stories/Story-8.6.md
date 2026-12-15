# Story 8.6 — Inbound authentication for streamable-HTTP transport

**Status:** Done ? transport/auth.py InboundAuthMiddleware gates all routes with constant-time hmac.compare_digest verification; /health/* stays open, /metrics follows MCP_METRICS_PUBLIC; test_transports.py exercises the HTTP surface. Verified 2026-12.

**Story Points:** 5

As a security engineer,
I want the HTTP transport to support enforced inbound bearer authentication via `MCP_REQUIRE_INBOUND_AUTH` and `MCP_INBOUND_TOKEN` (or a configured FastMCP auth provider),
so that anyone who can route to the port cannot invoke tools, resources, or prompts without a valid credential.

## Acceptance Criteria

- With `MCP_REQUIRE_INBOUND_AUTH=true`, every request lacking a valid bearer credential is rejected — including `tools/call`, resource reads, and prompt gets — with a generic 401 surface.
- Token comparison uses `hmac.compare_digest` (constant time), consistent with the existing confirmation-token discipline.
- `/health/live` and `/health/ready` remain unauthenticated for orchestrator probes; `/metrics` requires inbound auth unless `MCP_METRICS_PUBLIC=true`.
- With auth disabled, startup logs a loud warning that the HTTP listener is unauthenticated; the `0.0.0.0` bind default is documented as development-only.
- STDIO transport requires no inbound credential and opens no network listener.
- When `MCP_BEARER_PASSTHROUGH` is enabled, the verified inbound `Authorization` header is the same header replayed upstream — documented interplay.
- Tests cover: unauthenticated rejection on tools/resources/prompts, valid-token acceptance, health-route exemption, metrics gating both ways, and STDIO unaffected.

## Dependencies

- Story 8.1 (threat model names unauthenticated HTTP as the top client-side risk).

## References

- Epic — [OWASP Security Hardening — Dynamic MCP Server](../../epics/epic-08-OWASP-Security.md), §2.4 Boundary D, AC-04; A01 Broken Access Control, A07 Identification & Authn Failures
