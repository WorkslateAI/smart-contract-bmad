# Story 10.6 — Implement Stage 4: Reconciliation Reporting and Proposed Adjusting Journal Entries

**Story Points:** 8
**Status:** Done — renumbered to Stage 4 per the revised epic workflow (2026-12-16); acceptance criteria unchanged.

> Stage numbering note: under the revised epic, reporting & proposed adjusting entries is Stage 4 (previously numbered Stage 5). Approval marks entries as approved only — the platform never posts entries to any ledger.

As an accountant,
I want structured reconciliation reports and proposed adjusting journal entries generated automatically,
so that financial close documentation is produced without manual report assembly.

## Acceptance Criteria

- Reconciliation report includes beginning/ending balances, matched summary, outstanding deposits, outstanding checks, and exceptions.
- Report output is available in structured machine-readable form (JSON) and human-readable form (Markdown/HTML or PDF).
- Proposed adjusting journal entries are generated for bank-side and ledger-side reconciling items.
- Journal entries reference the specific transactions and accounts that justify them.
- Journal entries are marked PROPOSED — never auto-posted.
- Reports carry dataset identifiers and timestamps for audit traceability.
- Unit tests validate report correctness against fixture reconciliations.

## Dependencies

- Story 10.5 — deterministic reconciliation.

## References

- Epic — [Intelligent Accounting Reconciliation MCP Platform](../../epics/epic-10-reconciliation.md), Objectives 6–7
