# Story 6.13 — Refactor sweep

**Status:** Done ? single authoritative normalized-operation pipeline confirmed: parser output is the only model consumed downstream; one error-mapping path (to_client_error) from upstream failure to MCP surface; ruff/mypy clean across 42 source files. Verified 2026-12.

**Priority:** P1 — must land before end-to-end verification.

As a development team,
I want the parsing, generation, execution, and configuration layers reviewed and consolidated after the feature stories,
so that duplicated spec-walking, divergent error paths, and deferred cleanup do not remain in the framework.

## Acceptance Criteria

- Code from Stories 6.1–6.12 is inspected for duplicated `$ref` handling, parallel request-building or error-mapping logic, redundant configuration keys, inconsistent naming across layers, and deferred cleanup; agreed cleanup is completed.
- There is a single authoritative normalized operation model — the parser output is the only model consumed by generation, validation, and execution; no layer re-parses the raw spec.
- Error mapping has one implementation path from upstream failure to MCP error surface; the taxonomy from Story 6.9 is the only error contract.
- Cleanup does not weaken spec validation, Pydantic argument enforcement, authorization gating, retry policy, or the sanitization guarantees from Stories 6.8–6.9.
- The full lint, type-check, and test suite passes after cleanup; documentation is updated wherever cleanup changed configuration keys, module names, or defaults.

## Dependencies

- Stories 6.1–6.12 must be complete.

## References

- Epic — [Dynamic MCP Server Generation from OpenAPI Specifications](../../epics/epic-06-MCPserver.md), Architecture Constraints (SOLID, clean architecture)
