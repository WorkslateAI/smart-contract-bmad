# Story 6.3 — Operation and schema parsing with `$ref` resolution

**Status:** Done ? parsing/parser.py extracts full operation surface with nested $ref resolution, circular-ref markers, and deterministic naming; test_parser.py covers all acceptance behaviors including unresolvable-ref skipping. Verified 2026-12.

**Priority:** P0 — produces the normalized model consumed by generation.

As an integration engineer,
I want a normalized internal model of every spec operation and schema with `$ref` references resolved,
so that downstream generation never re-walks raw spec trees.

## Acceptance Criteria

- The parser extracts, per operation: `operationId`, HTTP method, path template, path/query/header/cookie parameters, request body media types, response schemas, security requirements, tags, and summary/description.
- Local `$ref` references (`components/schemas`, `parameters`, `requestBodies`, `responses`) are fully resolved, including nested references; circular references are detected and handled with defined, non-crashing behavior.
- Operations missing `operationId` receive a deterministic generated name derived from method and path.
- Constructs the framework cannot map are skipped with a logged warning at load time rather than crashing generation.
- The output is a single normalized operation model — the authoritative input to model generation (Story 6.4) and tool registration (Story 6.5).
- Unit tests cover: nested and chained `$ref`s, circular references, inline versus component schemas, all HTTP methods, multi-content-type bodies, and operations with spec-level versus global security.

## Dependencies

- Story 6.2 (validated spec ingestion).

## References

- Epic — [Dynamic MCP Server Generation from OpenAPI Specifications](../../epics/epic-06-MCPserver.md), Technical Requirements 2–3
