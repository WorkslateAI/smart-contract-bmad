# Story 5.5 — Standardize authentication and authorization failure responses

**Status:** Done ? failure responses standardized: generic 401 with WWW-Authenticate challenge and 403 JSON bodies, no token/internal detail leakage, verified in SecurityConfigurationTest. Verified 2026-12.

As an API consumer,
I want consistent, safe error responses when authentication or authorization fails,
so that clients can distinguish missing credentials from insufficient permissions without the service leaking internals.

## Acceptance Criteria

- Missing, malformed, expired, or invalid JWTs produce HTTP 401 with the JSON `{"error":"unauthorized"}` body and a `WWW-Authenticate` challenge header conforming to RFC 6750.
- An authenticated principal lacking the required role or scope produces HTTP 403 with the JSON `{"error":"forbidden"}` body.
- No response body, log statement, or header exposes token contents, signing material, internal exception types, stack traces, or Keycloak endpoint details beyond the challenge header.
- Every denied request is recorded through `SecurityAuditLogger`'s authentication-denied and authorization-denied events, matching the observability behavior already in place.
- The entry-point and access-denied handlers cover both the filter-chain `exceptionHandling` and the `oauth2ResourceServer` paths, as the current `safeEntryPoint`/`safeDeniedHandler` wiring does.
- Status, JSON body shape, and challenge header for each failure mode are verifiable through automated tests.

## Dependencies

- Story 5.4 defines the route policy whose failures this story standardizes.

## References

- Epic — [Change OIDC](../../epics/epic-05-changeOIDC.md), Implementation Requirements 7
- Security guidance — [Security baseline](../../security.md), Headers, CSP, and audit
