# Story 8.7 — Harden credential handling and OAuth2 token endpoint validation

**Status:** Done ? OAuth2 tokenUrl requires HTTPS with optional host allowlist validated before any token request; cached tokens held as SecretStr; *_FILE permission warnings in settings. Verified 2026-12.

**Story Points:** 3

As a security engineer,
I want spec-supplied OAuth2 `tokenUrl` values validated and cached tokens kept under `SecretStr` discipline,
so that a hostile spec cannot redirect client-secret material to attacker infrastructure and no token leaks through reprs, dumps, or error surfaces.

## Acceptance Criteria

- OAuth2 `tokenUrl` resolved from the spec requires HTTPS and, when `MCP_OAUTH2_ALLOWED_TOKEN_HOSTS` is set, must match the allowlist; violations raise `UpstreamAuthError` with a generic message before any token request is attempted.
- Env override (`MCP_CRED_*_TOKEN_URL`) keeps precedence over the spec value (existing behavior); overrides bypass the spec host check but are still HTTPS-validated.
- The cached access token in `OAuth2ClientCredentials` is stored as `SecretStr` (or equivalent non-repr wrapper) — `repr` of the provider never exposes it.
- `resolve_secret` warns (structured `event` log) when a `*_FILE` credential file is world-readable on platforms exposing mode bits.
- `MCP_BEARER_PASSTHROUGH` semantics are documented: the inbound `Authorization` header is replayed upstream verbatim, and with inbound auth (Story 8.6) it doubles as the caller credential.
- Tests cover: spec `tokenUrl` http:// rejection, non-allowlisted host rejection, env-override precedence, token not present in provider repr, and file-permission warning.

## Dependencies

- Stories 8.1 and 8.6 (passthrough documentation depends on the inbound-auth decision).

## References

- Epic — [OWASP Security Hardening — Dynamic MCP Server](../../epics/epic-08-OWASP-Security.md), §2.5 Credentials and Tokens, AC-05; A02 Cryptographic Failures, A10 SSRF
