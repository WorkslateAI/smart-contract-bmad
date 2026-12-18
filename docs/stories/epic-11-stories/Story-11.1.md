# Story 11.1 — Process Design, Architecture Diagram, and Central Variable Schema

**Story Points:** 5
**Status:** Ready

As a process architect,
I want a validated seven-stage process design, architecture diagram, and central process-variable schema,
so that all downstream BPMN implementation stories share one contract and one structural blueprint.

## Acceptance Criteria

- A workflow architecture diagram is produced showing all seven stages and both entry paths (form submission, MCP trigger) converging into a single exclusive gateway.
- The exact logical sequence is preserved: Step 1 dual entry → Step 2 Bedrock AI agent → Step 3 ad-hoc subprocess → Step 4 iterative AI evaluation loop → Step 5 human approval → Step 6 dispute gateway/Kafka → Step 7 consolidated response to Claude.
- No stages are merged, reordered, or substituted with a generic service-task-only workflow.
- A central process-variable schema is defined covering: input documents, extracted transaction data, normalized financial records, MCP execution results, AI analysis, reconciliation findings, approval decisions, dispute events, and final response.
- Each variable has a declared name, type, owning stage, and producer/consumer mapping.
- The schema and diagram are reviewed and versioned in the repository for implementation stories to reference.
- No BPMN executable XML is implemented in this story.

## Dependencies

- None — this story seeds the rest of the epic.

## References

- Epic — [Camunda BPMN Reconciliation Workflow](../../epics/epic-11-workflow.md)
