# Story 11.7 — Human Approval User Task

**Story Points:** 5
**Status:** Ready

As a financial operations approver,
I want a Camunda User Task presenting the consolidated reconciliation results for approval,
so that a human decision is recorded before dispute processing and final response.

## Acceptance Criteria

- A Camunda User Task is implemented in the executable BPMN after the iteration loop exits.
- The approval task presents: reconciliation summary, matched transactions, unmatched transactions, disputed transactions, financial differences, confidence scores, and supporting evidence — bound to mapped process variables with no unmapped presentation data.
- The task supports exactly three outcomes: `APPROVED`, `REJECTED`, and `INVESTIGATION_REQUIRED`.
- Approver identity, approval decision, comments, and approval timestamp are captured and persisted in the `approvalDecision` and `approverIdentity` process variables per the central schema.
- The completed approval decision routes to the Step 6 dispute-processing Exclusive Gateway.
- Assignment rules (candidate group or assignee) are externalized in configuration, not hardcoded in the BPMN.
- Tests cover each of the three outcomes and verify persistence of approver identity, decision, comments, and timestamp.

## Dependencies

- Story 11.1 — process design and variable schema.
- Story 11.5 — iteration loop exit feeding the approval task.
- Story 11.6 — reconciliation findings presented in the approval form.

## References

- Epic — [Implement and Deploy AI-Powered Financial Reconciliation Workflow](../../epics/epic-11-workflow.md), Section 3 Step 5 (Human Approval)
