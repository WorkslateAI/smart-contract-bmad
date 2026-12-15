# Story 6.4 — Dynamic Pydantic argument models for generated tools

**Status:** Done ? generation/arguments.py builds dynamic Pydantic models preserving constraints, enums, patterns, nested composition, keyword aliasing, Decimal for numbers; test_arguments.py covers all nine acceptance behaviors. Verified 2026-12.

**Priority:** P0 — required before tools can accept validated input.

As an integration engineer,
I want Pydantic models generated dynamically from operation parameter and request-body schemas,
so that every generated MCP tool validates its arguments against the OpenAPI contract before any HTTP call is made.

## Acceptance Criteria

- Each operation's parameters and request body produce a dynamic Pydantic model covering the full argument surface: path, query, header parameters and body fields.
- OpenAPI constraints are preserved in the generated models: `required`, `enum`, `pattern`, `min`/`max`, `format`, and nested object composition (`allOf`/`oneOf`/`anyOf` where supported; unrepresentable compositions follow a documented fallback).
- Field names that collide with Python keywords or invalid identifiers are deterministically aliased while preserving the wire name sent to the REST API.
- Invalid arguments surface structured validation errors to the MCP caller identifying the offending field; no request reaches the HTTP layer.
- Serialization is type-faithful — integer amounts stay integers, decimals are not coerced through float, and required fields are never silently defaulted.
- Unit tests cover: constraint enforcement, enum rejection, nested object validation, aliased field names, required-field omission, and exact-type serialization.

## Open Decisions

- Decide the composition fallback for `oneOf`/`anyOf` (first-match validation versus discriminated unions) and document it.

## Dependencies

- Story 6.3 (normalized operation model).

## References

- Epic — [Dynamic MCP Server Generation from OpenAPI Specifications](../../epics/epic-06-MCPserver.md), Technical Requirement 5, Architecture Constraints
