# Story 6.10 — MCP resources and prompts where applicable

**Status:** Done ? generation/resources.py publishes sanitized spec/tool-catalog resources and generated prompt templates; test_resources_prompts.py verifies listing, resolution, and the no-secret-material guarantee. Verified 2026-12.

**Priority:** P2 — enhances client experience; tools already function without it.

As an MCP client operator,
I want the generated server to expose useful MCP resources and prompts alongside its tools,
so that agents can inspect the API surface and invoke common workflows with guidance.

## Acceptance Criteria

- The server publishes MCP resources that expose the ingested OpenAPI document (or a sanitized view of it) and the generated tool catalog, so clients can introspect the API surface without listing tools repeatedly.
- Where the spec supports it, prompt templates guide common workflows (for example "look up a resource by id", "submit a request with required fields") generated from operation metadata — no hand-written endpoint-specific prompts.
- Resources and prompts carry the same sanitization guarantees as tool surfaces — no credentials, internal URLs, or secrets are exposed.
- Generation remains dynamic: resources and prompts derive from the spec at startup, so a spec change updates them without code changes.
- Tests cover: a client can list and read resources, prompts resolve with correct argument slots, and the content contains no secret material.

## Open Decisions

- Decide the concrete resource URIs and prompt naming scheme; record in the module README.
- Confirm which spec constructs (tags, external docs, examples) warrant their own resources versus staying embedded in tool metadata.

## Dependencies

- Story 6.5 (generated tool catalog exists to be exposed); Stories 6.8–6.9 for sanitization and error conventions.

## References

- Epic — [Dynamic MCP Server Generation from OpenAPI Specifications](../../epics/epic-06-MCPserver.md), Technical Requirement 11
