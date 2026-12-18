# Story 10.4 — Implement Stage 2: Transaction Categorization with Chart of Accounts

**Story Points:** 8
**Status:** Done — renumbered to Stage 2 per the revised epic workflow (2026-12-16); acceptance criteria unchanged.

> Stage numbering note: under the revised epic, Stage 1 now covers ingestion AND standardization, so categorization is Stage 2 (previously numbered Stage 3).

As an accountant,
I want transactions automatically categorized using a configurable chart of accounts,
so that each transaction is assigned the correct accounting category without manual tagging.

## Acceptance Criteria

- A configurable chart of accounts can be loaded and maintained (account code, name, matching rules).
- Categorization rules match transactions by description, reference, amount range, or counterparty patterns.
- Each standardized transaction receives an account category or an explicit "uncategorized" flag.
- Rule priority and conflict resolution are deterministic.
- Categorization confidence or match basis is recorded per transaction.
- Uncategorized transactions are reported as exceptions for human review.
- Chart of accounts changes are versioned for audit traceability.
- Unit tests cover rule matching, priority, and uncategorized handling.

## Dependencies

- Story 10.3 — transaction standardization.

## References

- Epic — [Intelligent Accounting Reconciliation MCP Platform](../../epics/epic-10-reconciliation.md), Objective 3
