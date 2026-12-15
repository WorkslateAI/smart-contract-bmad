# Story 6.11 — STDIO and streamable-HTTP transport modes

**Status:** Done ? transport/runner.py implements configuration-driven STDIO/streamable-HTTP selection with identical tool surface; test_transports.py exercises the HTTP transport end-to-end in-process. Verified 2026-12.

**Priority:** P1 — required for real deployment topologies.

As an MCP client operator,
I want the generated server to run over STDIO for local agent integration and over streamable HTTP for networked clients,
so that the same generated server supports both deployment topologies.

## Acceptance Criteria

- The server runs in STDIO mode for local agent and CLI integration (for example Claude Desktop, agent harnesses) using the current stable FastMCP transport API.
- The server runs in streamable-HTTP mode for networked MCP clients, bound to a configurable host and port supplied through externalized configuration.
- Transport selection is configuration-driven at startup — the same build serves either mode without code changes.
- The tool surface, authorization policy, and error handling are identical across both transports; no capability diverges by transport.
- The HTTP transport applies the sanitization and generic-error guarantees from Stories 6.8–6.9; no secrets are exposed through HTTP error responses or headers.
- Integration tests cover: an MCP client connects over each transport, lists tools, and invokes a tool successfully; a denied operation fails identically on both.

## Dependencies

- Stories 6.5, 6.8, and 6.9 (generated tools, authorization, and standardized errors must behave identically across transports).

## References

- Epic — [Dynamic MCP Server Generation from OpenAPI Specifications](../../epics/epic-06-MCPserver.md), Technical Requirement 12, Architecture Constraints (current stable FastMCP API)
