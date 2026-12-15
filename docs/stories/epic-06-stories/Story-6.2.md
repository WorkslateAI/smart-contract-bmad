# Story 6.2 — OpenAPI specification ingestion and validation

**Status:** Done ? parsing/loader.py accepts JSON/YAML from file or HTTP(S) URL via externalized config; validation failures abort startup with typed SpecLoadError; test_loader.py covers valid/invalid/Swagger-2.0/malformed/unreachable cases. Verified 2026-12.

**Priority:** P0 — all generation depends on a validated spec.

As an integration engineer,
I want the framework to load OpenAPI 3.x JSON or YAML documents from a configurable file path or URL and validate them,
so that only well-formed specifications proceed to parsing and tool generation.

## Acceptance Criteria

- The loader accepts OpenAPI documents in JSON and YAML from a local file path or an HTTP(S) URL; the source is supplied through externalized configuration (environment variable or config file), never hardcoded.
- Documents are validated as OpenAPI 3.x; Swagger 2.0, non-OpenAPI documents, and malformed JSON/YAML are rejected with a clear, actionable error identifying the failure.
- Validation failure aborts startup — the server never exposes a partial or undefined tool surface from an invalid spec.
- Spec source configuration supports changing the target API without code changes, keeping the MCP server independent of the REST backend.
- Unit tests cover: valid JSON and YAML specs load successfully; wrong spec version is rejected; malformed documents are rejected; unreachable or non-200 URL sources produce a clear startup error.

## Dependencies

- Story 6.1 (project scaffold and tooling).

## References

- Epic — [Dynamic MCP Server Generation from OpenAPI Specifications](../../epics/epic-06-MCPserver.md), Technical Requirement 1
