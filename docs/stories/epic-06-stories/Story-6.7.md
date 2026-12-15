# Story 6.7 — Authentication strategies for upstream REST calls

**Status:** Done ? security/auth.py implements apiKey/bearer/oauth2-client-credentials strategies with token caching and refresh; test_auth.py covers injection, passthrough, fail-fast on missing credentials, and OAuth2 lifecycle (11 tests). Verified 2026-12.

**Priority:** P1 — required before secured operations can execute.

As an API consumer,
I want the framework to satisfy OpenAPI security schemes — API key, JWT bearer, and OAuth2 — per operation,
so that secured backend endpoints can be invoked through generated tools.

## Acceptance Criteria

- `securitySchemes` from the spec map to implemented strategies: `apiKey` (header/query/cookie), `http` bearer (JWT passthrough or configured token), and `oauth2` client-credentials token acquisition and refresh.
- Per-operation security requirements are honored: an operation with no security requirement is callable without credentials; an operation requiring a scheme fails fast with a clear configuration error when that credential is unavailable — it is never invoked unauthenticated.
- OAuth2 access tokens are cached and refreshed on expiry; concurrent tool calls share the token lifecycle without duplicate token requests.
- Bearer/token pass-through mode lets the MCP caller's token be forwarded to the upstream API where the deployment supports it; the mode is explicitly configured, never implicit.
- All strategy selection is derived from the spec and externalized configuration; no credentials are hardcoded or committed.
- Upstream transport security is externalized alongside the auth schemes: `MCP_TLS_CA_BUNDLE` pins a custom CA for server verification, `MCP_TLS_CLIENT_CERT`/`MCP_TLS_CLIENT_KEY` (optional `MCP_TLS_CLIENT_KEY_PASSWORD`) present a client identity for mutual TLS, and `MCP_TLS_INSECURE` is an explicit dev-only escape hatch mutually exclusive with a CA bundle. Invalid combinations — key without cert, insecure mode plus a CA bundle, or unreadable/mismatched PEM files — fail fast at startup with a configuration error; the shared executor presents the client certificate on every upstream call when configured.
- Tests cover: correct credential injection per scheme, token cache and refresh behavior, missing-credential failure, per-operation security resolution, and the TLS matrix (key-without-cert rejection, insecure/CA-bundle conflict, default verification, insecure context, missing client-cert file, SSL context wiring into the executor).

## Open Decisions

- Decide whether MCP-client-to-server authentication (protecting the tool surface itself) is in scope for this epic or deferred; record the decision. The epic's stated requirements cover upstream authentication only.

## Dependencies

- Stories 6.5 and 6.6 (generated tools and execution layer to attach strategies to).

## References

- Epic — [Dynamic MCP Server Generation from OpenAPI Specifications](../../epics/epic-06-MCPserver.md), Technical Requirement 8
- Security guidance — [Security baseline](../../security.md), Secret handling and operations
- mTLS material — [Workslate-PKI](../../../Workslate-PKI/README.md) (`ca/root-ca.crt`, `certificates/client/client.{crt,key}`)
