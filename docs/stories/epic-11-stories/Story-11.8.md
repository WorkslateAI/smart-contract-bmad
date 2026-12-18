# Story 11.8 — Consolidated Reconciliation Response to Claude MCP Client

**Story Points:** 8
**Status:** Ready

As an MCP client integrator,
I want a final response stage that returns complete, structured reconciliation results to Claude through the `reconcile-transfer` tool interaction,
so that Claude receives machine-readable results rather than unformatted text.

## Acceptance Criteria

- A final response stage returns the completed reconciliation results through the MCP tool interaction associated with `reconcile-transfer`.
- The response contains all thirteen required elements: reconciliation execution ID; overall reconciliation status; source document references; total transactions processed; matched transaction count; unmatched transaction count; disputed transaction count; total matched financial value; total discrepancy value; approval status and approver details; Kafka dispute publication status; reconciliation evidence references; execution timestamps.
- The response is structured (typed schema), not unformatted text; a documented Claude response contract defines field names, types, and nullability.
- Asynchronous execution: a correlation-based completion response mechanism is implemented (correlation ID propagated from process start to response delivery).
- Synchronous execution: the result is returned only when the workflow has completed.
- Response assembly reads exclusively from the central process-variable schema, no ad-hoc variable access.
- Tests cover both synchronous completion and asynchronous correlation-based delivery, including the no-dispute path (Kafka status reports skipped).

## Dependencies

- Story 11.7 — Kafka publication status feeds the response.
- Story 11.2 — the `reconcile-transfer` MCP tool contract is defined at entry.

## References

- Epic — [Camunda BPMN Reconciliation Workflow](../../epics/epic-11-workflow.md), Step 7
