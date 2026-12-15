# Story 6.14 — End-to-end verification against a live REST API

**Status:** Done - implemented and verified 2026-12. tests/test_e2e.py is the consolidated end-to-end suite: a live threaded HTTP upstream (no mocks/stubs) serves read/write/secured/failure endpoints; a real MCP client verifies the generated tool surface, the live read path, confirmation-gated writes (denied without, executed with), and typed sanitized errors for unreachable upstreams; both transports verified - streamable HTTP in-process and a spawned STDIO child process with identical surface. 4/4 green locally 2026-12-15; evidence recorded in mcp-server/README.md. The full suite runs in CI through the python-mcp job.

**Priority:** P1 — proves the epic acceptance criteria rather than inferring them from mocks.

As a development team,
I want the generated server exercised end-to-end against a running REST API and a real MCP client,
so that spec-to-tool generation, secured execution, and both transports are proven in a live path.

## Acceptance Criteria

- A representative OpenAPI 3.x spec — covering read and write operations, `$ref` schemas, and at least one API-key or bearer-secured operation — is used to boot the generated server; the contracts API's own OpenAPI output or a documented test API (for example httpbin or a local fixture) serves as the upstream.
- A real MCP client lists tools and observes the generated tool surface matching the spec's operations, then calls a read operation and receives the upstream response.
- A sensitive write operation is exercised: denied without the required authorization/confirmation, executed with it — the call is auditable through the structured log.
- Upstream failure paths are exercised: an unreachable backend and a non-2xx response both surface as typed, sanitized MCP errors with no secret leakage.
- Both transports are verified: the same generated server is exercised over STDIO and over streamable HTTP with identical results.
- Verification evidence (commands, tool listings, sanitized output) is recorded in the module README or a validation note; no real credentials, tokens, or secrets appear in committed artifacts.
- The full automated suite — unit, integration, and container tests — passes in CI alongside the unchanged existing gates.

## Dependencies

- Story 6.13 (refactor sweep) must be complete so the verified framework is final.

## References

- Epic — [Dynamic MCP Server Generation from OpenAPI Specifications](../../epics/epic-06-MCPserver.md), Acceptance Criteria, Definition of Done
- Security guidance — [Security baseline](../../security.md), Verification and CI gates
