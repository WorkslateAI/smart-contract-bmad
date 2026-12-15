# Story 6.9 — Standardized exception handling and observability

**Status:** Done ? observability/errors.py defines the typed taxonomy mapped to sanitized MCP surfaces; structured logging with correlation IDs; test_tools.py::test_upstream_failure_sanitized and test_metrics_recorded verify the contract. Verified 2026-12.

**Priority:** P1 — required before any deployment story.

As an operations engineer,
I want a consistent error taxonomy, structured logging, and metrics across every generated tool call,
so that failures are diagnosable without exposing secrets or internal details.

## Acceptance Criteria

- A standardized exception taxonomy covers validation errors, upstream HTTP errors, authentication/authorization failures, transport failures, and spec-loading failures; each maps to a defined MCP error surface so callers see predictable, typed results.
- Error responses are generic — they never leak credentials, raw response bodies containing sensitive data, stack traces, or internal configuration.
- Structured (JSON) logs include a correlation identifier propagated through spec load, tool invocation, and the upstream call; logs never contain credentials, tokens, request bodies, or response bodies.
- Metrics record per-tool call counts, latency, and error rates; an optional distributed-tracing hook (for example OpenTelemetry) is documented and disabled by default.
- Startup validation failures produce a single actionable error rather than a partial server.
- Tests cover: each error category surfaces correctly through the MCP layer, log records contain correlation ids and no secrets, and metric emission per tool call.

## Dependencies

- Stories 6.5–6.8 (tool path, execution, auth layers to instrument); refines the basic error surface introduced in Story 6.6.

## References

- Epic — [Dynamic MCP Server Generation from OpenAPI Specifications](../../epics/epic-06-MCPserver.md), Technical Requirement 10
- Security guidance — [Security baseline](../../security.md), Headers, CSP, and audit
