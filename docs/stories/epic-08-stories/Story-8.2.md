# Story 8.2 — Harden remote spec fetch against SSRF

**Status:** Done ? parsing/loader.py implements the full egress policy: https-by-default with opt-in, host allowlist, post-DNS private/loopback/reserved blocking re-checked per redirect hop, bounded redirects, streamed byte cap, SHA-256 pinning. Verified 2026-12.

**Story Points:** 5

As a platform engineer,
I want the `MCP_SPEC_SOURCE` URL fetch to enforce an egress policy — HTTPS by default, host allowlist, private-IP blocking after DNS resolution, bounded redirects, and streamed size enforcement,
so that a hostile or careless spec source cannot turn the server's startup fetch into an SSRF primitive or a memory bomb.

## Acceptance Criteria

- `load_spec` rejects `http://` spec sources unless `MCP_SPEC_ALLOW_INSECURE_HTTP=true`; `https://` remains the default.
- `MCP_SPEC_ALLOWED_HOSTS` (comma-separated) restricts fetch targets; when unset any public host is allowed but private/loopback/link-local/reserved addresses are still blocked when `MCP_SPEC_BLOCK_PRIVATE_IPS=true` (default for URL sources).
- IP checks run on the resolved address before connect and are re-checked on every redirect hop; redirects are limited to 3 and must not escape the allowlist.
- The 10 MiB cap is enforced while streaming the response body (early abort on `Content-Length` or cumulative chunk size), not only after `response.content` materialization.
- `MCP_SPEC_SHA256`, when set, verifies the fetched document hash before validation and fails with `SpecLoadError` on mismatch.
- Every rejection logs a structured `event` field (`spec_fetch_denied`) and raises `SpecLoadError` with a generic message — resolved IPs are never echoed.
- Tests cover: `http://` rejection and opt-in, loopback/link-local/private-CIDR denial, DNS-name → private-IP denial, redirect to private IP, allowlist enforcement, over-cap streamed body, and SHA-256 match/mismatch.

## Dependencies

- Story 8.1 (threat model defines the egress policy intent).

## References

- Epic — [OWASP Security Hardening — Dynamic MCP Server](../../epics/epic-08-OWASP-Security.md), §2.1 Boundary A, AC-01; A10 SSRF
