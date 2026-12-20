# Story 11.9 — Consolidated Response Worker and Asynchronous Completion

**Story Points:** 5
**Status:** Ready

As an MCP client integrator,
I want the `reconciliation.response.publish` worker consolidating workflow results into a structured JSON response returned through the MCP `reconcile` interaction,
so that Claude receives a complete, machine-readable summary of the reconciliation execution.

## Acceptance Criteria

- `FinalResponseWorker` implements job type `reconciliation.response.publish` using the reusable worker pattern.
- The worker consolidates reconciliation results from process variables into a structured JSON response containing: execution ID and process status, source document references, matched/unmatched/disputed transaction counts, financial reconciliation totals (matched value and discrepancy value), approval information (decision, approver, timestamp, comments), Kafka dispute publication status, evidence references, and execution timestamps.
- The structured response is stored in the `finalReconciliationResponse` process variable per the central schema.
- The final response is returned through the MCP `reconcile` interaction — Claude receives the defined JSON contract, never an unformatted text result.
- Asynchronous completion is supported using correlation IDs: the correct caller retrieves the correct result after workflow completion.
- For synchronous execution, the result is returned only when the workflow has fully completed.
- The response contract is versioned and documented alongside the other integration contracts.
- Tests cover: complete response field population, structured format conformance, correlation-based asynchronous delivery, and synchronous completion behavior.

## Dependencies

- Story 11.1 — variable schema.
- Story 11.2 — reusable worker pattern.
- Story 11.7 — approval outcome details.
- Story 11.8 — Kafka publication status feeding the response.

## References

- Epic — [Implement and Deploy AI-Powered Financial Reconciliation Workflow](../../epics/epic-11-workflow.md), Section 3 Step 7 (Consolidated Response to Claude)
