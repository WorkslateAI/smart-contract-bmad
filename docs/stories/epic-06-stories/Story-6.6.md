# Story 6.6 — Asynchronous HTTPX REST execution layer

**Status:** Done ? execution/client.py provides the shared async client with pooling, timeouts, bounded concurrency, safe-method-only retries, typed error mapping; test_execution.py verifies retry policy, error mapping, form encoding, TLS configuration. Verified 2026-12.

**Priority:** P0 — tools are non-functional without a transport to the backend.

As an integration engineer,
I want a shared async HTTPX client that renders requests from the normalized operation model and returns typed results,
so that generated tools execute real REST calls reliably.

## Acceptance Criteria

- A single shared `httpx.AsyncClient` with connection pooling, configurable timeouts, and bounded concurrency executes all tool calls.
- Requests are built entirely from the operation model: path-template substitution, query/header serialization, and body encoding for `application/json` plus at least one additional documented media type (for example `multipart/form-data` or `application/x-www-form-urlencoded`).
- Retries apply only to safe/idempotent methods (GET/HEAD/OPTIONS/PUT/DELETE with spec-declared idempotency); POST calls never auto-retry.
- Non-2xx responses map to typed errors carrying status and a sanitized body; response bodies are validated against the operation's response schema when one is declared, with a documented pass-through for undeclared responses.
- Transport failures (timeouts, connection errors) produce typed errors, never unhandled exceptions escaping to the MCP layer.
- The backend base URL is fully externalized; no API paths or hostnames are hardcoded.
- Unit and integration tests cover: parameter substitution, serialization formats, retry policy per method, status-code mapping, response validation, and timeout behavior using a stub server (for example `respx` or a test HTTP fixture).

## Dependencies

- Story 6.3 (normalized operation model); Story 6.4 for typed argument payloads.

## References

- Epic — [Dynamic MCP Server Generation from OpenAPI Specifications](../../epics/epic-06-MCPserver.md), Technical Requirement 7
