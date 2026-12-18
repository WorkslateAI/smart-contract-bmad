# Story 11.6 — Human Approval User Task

**Story Points:** 5
**Status:** Ready

As a financial operations specialist,
I want a Camunda user task presenting the consolidated reconciliation results for human approval,
so that a qualified approver can approve, reject, or request additional investigation before results are finalized.

## Acceptance Criteria

- A Camunda user task is created for reconciliation approval.
- The approval task presents: consolidated reconciliation summary, matched transaction details, unmatched transactions, disputed transactions, financial differences, AI confidence scores, and supporting reconciliation evidence.
- Three approval outcomes are supported: approved, rejected, requires additional investigation.
- Approver identity, timestamp, decision, and comments are persisted in process variables per the central schema.
- The completed approval decision is routed to the Step 6 dispute gateway.
- The approval form/task UI binding is defined (Camunda Forms or tasklist integration).
- Assignment rules (candidate group or assignee resolution) are configurable.
- Tests verify decision persistence and correct routing for each of the three outcomes.

## Dependencies

- Story 11.5 — iteration loop exit feeds the approval task.

## References

- Epic — [Camunda BPMN Reconciliation Workflow](../../epics/epic-11-workflow.md), Step 5
