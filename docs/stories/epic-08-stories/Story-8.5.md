# Story 8.5 — Bound upstream responses and redirect credential safety

**Status:** Done ? execution/client.py streams bounded responses aborting over-limit bodies, bounds redirects with cross-origin credential stripping, and rejects CR/LF in header/cookie arguments. Verified 2026-12.

**Story Points:** 5

As a platform engineer,
I want upstream responses byte-bounded and redirect handling made credential-safe,
so that a hostile upstream cannot exhaust server memory with unbounded bodies or strip credentials off the intended origin via redirects.

## Acceptance Criteria

- `RestExecutor` enforces `MCP_MAX_RESPONSE_BYTES` (default 8 MiB) by streaming the body and aborting early — over-limit responses raise `UpstreamTransportError` (or a new typed code if materially different) and never materialize the full body in memory.
- `follow_redirects` is bounded (`max_redirects`, default 5) and `Authorization`/`Cookie` headers injected by `AuthRegistry` are never forwarded to a different origin; cross-origin redirect is rejected or stripped — the behavior is configurable and documented.
- Header and cookie argument values containing CR or LF are rejected in `build_request` with `ToolValidationError` before reaching httpx.
- Serialized request bodies are bounded by `MCP_MAX_REQUEST_BYTES`; over-limit arguments fail validation before dispatch.
- Error excerpts stay within the existing 300-byte sanitize; a test proves no request credential appears in any `UpstreamHttpError`/`UpstreamTransportError` surface.
- Tests cover: over-limit streamed body abort, redirect chain bound, cross-origin redirect without credential leak, CRLF rejection in header/cookie args, and request-body ceiling.

## Dependencies

- Story 8.1; Story 8.4 (argument ceilings feed the request-body bound).

## References

- Epic — [OWASP Security Hardening — Dynamic MCP Server](../../epics/epic-08-OWASP-Security.md), §2.3 Boundary C, AC-03; A10 SSRF, A02 Cryptographic Failures
