# Story 10.8 — Implement Human Review and Approval Workflow (reconcile review/approve/reject)

**Story Points:** 5
**Status:** Revised — new acceptance criteria (marked †) are not yet evidence-verified; original scope was Done 2026-12-15.

As a finance controller,
I want mandatory human review and approval before any financial decision is finalized,
so that AI and automation never commit financial adjustments autonomously.

## Acceptance Criteria

- Review and approval happen inside the single reconcile tool via its actions — no separate review tools exist on the server. †
- `action: review` returns the run's exceptions, insights, and proposed adjusting entries for human inspection; it is read-only and mutates nothing. †
- `action: approve` and `action: reject` require the run ID, the reviewer's identity, and a decision per entry, with an optional comment. †
- Proposed journal entries require explicit human approval before being marked final.
- Claude (or any MCP client) may present entries and collect decisions, but must obtain each decision from the human — it never approves on its own. †
- Entries without a recorded decision remain pending; run state after decisions is approved / rejected / partially_reviewed. †
- Approval records capture reviewer identity, decision, timestamp, and comments.
- Rejected items are returned for re-investigation with recorded reasons.
- Approval marks proposed entries as approved only — the platform never posts entries to any ledger. †
- Unapproved entries can never be exported or reported as final.
- Every decision is written to the audit trail with a timestamp; the approval audit trail is immutable and queryable. †
- Because storage is in-memory, review/approve/reject calls must reach the same server process that executed the run; an unknown or expired run ID returns a structured error. †
- Unit tests validate the approval state machine, per-entry decisions, rejection flow, and the no-self-approval constraint for AI clients. †

## Dependencies

- Story 10.6 — reporting and journal entries.
- Story 10.7 — AI insights.

## References

- Epic — [Intelligent Accounting Reconciliation MCP Platform](../../epics/epic-10-reconciliation.md), Objective 9
