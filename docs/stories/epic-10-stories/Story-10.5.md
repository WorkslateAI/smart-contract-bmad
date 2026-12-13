# Story 10.5 — Implement Stage 4: Deterministic Bank-to-Ledger Reconciliation

**Story Points:** 13
**Status:** Done

As an accountant,
I want deterministic matching of bank transactions against ledger transactions,
so that matched, unmatched, duplicate, and timing-difference items are identified reliably.

## Acceptance Criteria

- Matching engine pairs bank and ledger transactions on amount, date, and reference using deterministic rules.
- Tolerance windows (date lag, minor amount variance) are configurable.
- Matched transactions are linked with a recorded match basis.
- Unmatched bank items and unmatched ledger items are separately enumerated.
- Duplicate payments are detected and flagged.
- Outstanding deposits and outstanding checks are identified.
- Timing differences (in-transit items) are classified distinctly from true exceptions.
- Matching logic is fully deterministic — identical inputs produce identical results.
- Every match decision is traceable with the rules applied.
- Unit and integration tests cover exact matches, tolerance matches, duplicates, and timing differences.

## Dependencies

- Story 10.4 — transaction categorization.

## References

- Epic — [Intelligent Accounting Reconciliation MCP Platform](../../epics/epic-10-reconcilliation.md), Objectives 4–5
