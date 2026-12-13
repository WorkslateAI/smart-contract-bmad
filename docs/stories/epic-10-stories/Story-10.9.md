# Story 10.9 — Expose Full Five-Stage Workflow as MCP Tools for Claude Orchestration

**Story Points:** 5
**Status:** Done

As a platform engineer,
I want all reconciliation capabilities exposed as cohesive MCP tools,
so that Claude can coordinate the complete five-stage workflow through natural-language interaction.

## Acceptance Criteria

- Each pipeline stage is exposed as a distinct MCP tool with typed input/output schemas.
- A workflow-orchestration tool or documented prompt flow chains the five stages end-to-end.
- Tool descriptions are written so Claude can correctly sequence ingestion → standardization → categorization → reconciliation → reporting.
- Intermediate artifacts are retrievable across tool calls via dataset/run identifiers.
- Error responses are structured so the MCP client can explain failures to the user.
- End-to-end integration test executes the full workflow through the MCP protocol with fixture data.
- Tool inventory and usage are documented.

## Dependencies

- Stories 10.2 through 10.8.

## References

- Epic — [Intelligent Accounting Reconciliation MCP Platform](../../epics/epic-10-reconcilliation.md), Objectives 10–11
