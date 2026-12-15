# Story 6.5 — Dynamic FastMCP tool generation and registration

**Status:** Done ? generation/tools.py registers one tool per operation with no hand-written endpoint functions; test_tools.py verifies the tool surface matches the spec, dynamic regeneration, and schema-carrying input contracts. Verified 2026-12.

**Priority:** P0 — the epic's core deliverable.

As an MCP client operator,
I want every REST operation in the spec exposed as a discoverable FastMCP tool generated at startup,
so that adding or changing API operations requires no hand-written tool code.

## Acceptance Criteria

- Every normalized operation registers as an MCP tool named deterministically from the operation identity (for example `get_orders_by_id`), carrying the spec's summary/description and the Pydantic argument schema as its input contract.
- Tool handlers delegate to the async execution layer (Story 6.6) — no endpoint-specific hand-written tool functions exist anywhere in the module.
- Tool descriptions surface required/optional arguments and the operation's security requirements so clients can reason about calls before invoking them.
- Regeneration is dynamic: adding a path to the spec and restarting produces the new tool without code changes; removing a path removes the tool.
- Name collisions between operations resolve deterministically and are logged at startup.
- Tests cover: an MCP client lists tools matching the spec's operations, calls a tool, and receives the upstream response; a spec change reflected at restart alters the tool surface.

## Dependencies

- Stories 6.3 and 6.4 (normalized model and argument models); the execution client is stubbed until Story 6.6 lands.

## References

- Epic — [Dynamic MCP Server Generation from OpenAPI Specifications](../../epics/epic-06-MCPserver.md), Technical Requirements 4 and 6, Architecture Constraints
