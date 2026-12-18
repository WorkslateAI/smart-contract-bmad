# Story 11.4 — Ad-Hoc Subprocess: MCP-Based Reconciliation Activities

**Story Points:** 13
**Status:** Ready

As a workflow implementer,
I want an ad-hoc subprocess containing twelve AI-assisted reconciliation activities, each mapped to an internal MCP tool,
so that reconciliation operations execute independently and selectively based on the reconciliation context.

## Acceptance Criteria

- A BPMN ad-hoc subprocess is created containing the following logical activities:
  1. Bank transaction extraction
  2. Internal ledger transaction extraction
  3. Invoice transaction extraction
  4. Transaction normalization
  5. Counterparty identification
  6. Transaction correlation and matching
  7. Amount and currency validation
  8. Date and reference validation
  9. Duplicate transaction detection
  10. Missing transaction identification
  11. Discrepancy and exception classification
  12. Reconciliation evidence generation
- Activities are independently executable and selectable based on reconciliation context (no fixed sequence hard-coded inside the ad-hoc scope).
- Each logical activity is mapped to an appropriate internal MCP tool with a defined input/output contract.
- MCP tool contracts are documented: name, input schema, output schema, error modes.
- Transaction-level traceability is maintained across all activities.
- Intermediate results are preserved in process variables per the central schema.
- Activities execute in appropriate order where dependencies require, or independently where dependencies permit.
- Subprocess output includes: matched transactions, unmatched transactions, disputed transactions, reconciliation exceptions, supporting evidence, confidence scores, consolidated reconciliation findings.
- Results are returned to Step 4 (AI agent iterative evaluation).
- Unit tests validate each MCP tool contract; integration tests validate the subprocess wiring.

## Dependencies

- Story 11.3 — AI agent provides initial reconciliation context.
- Epic 10 MCP server provides the underlying reconciliation capabilities the internal tools wrap.

## References

- Epic — [Camunda BPMN Reconciliation Workflow](../../epics/epic-11-workflow.md), Step 3
