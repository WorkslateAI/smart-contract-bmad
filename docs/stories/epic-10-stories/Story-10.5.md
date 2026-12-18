# Story 10.5 — Implement Stage 3: Deterministic Cross-Source Reconciliation (Invoices, Bank, Ledger)

**Story Points:** 13
**Status:** Revised — new acceptance criteria (marked †) are not yet evidence-verified; original scope was Done 2026-12-15.

As an accountant,
I want deterministic matching across customer invoices, bank transactions, and ledger transactions,
so that matched, unmatched, duplicate, and timing-difference items are identified reliably.

## Acceptance Criteria

- Reconciliation is Stage 3 of the revised five-stage workflow (previously numbered Stage 4). †
- Matching engine compares across all three sources — invoices, bank statements, and ledger — rather than bank against ledger only. †
- Invoice-to-bank matching verifies invoice settlement against bank receipts/payments on amount, date, and reference using deterministic rules. †
- Bank-to-ledger matching pairs bank and ledger transactions on amount, date, and reference using deterministic rules.
- Tolerance windows (date lag, minor amount variance) are configurable.
- Matched transactions are linked with a recorded match basis, including which sources participate in the match. †
- Unmatched invoice items, unmatched bank items, and unmatched ledger items are separately enumerated. †
- Duplicate payments are detected and flagged, using the duplicate-group IDs assigned during standardization where applicable. †
- Outstanding deposits and outstanding checks are identified.
- Timing differences (in-transit items) are classified distinctly from true exceptions.
- Matching logic is fully deterministic — identical inputs and configuration produce identical results.
- Matching operates on signed_amount as normalized in Stage 1; no re-normalization occurs at this stage. †
- Every match decision is traceable with the rules applied.
- Unit and integration tests cover exact matches, tolerance matches, three-source matches, duplicates, and timing differences. †

## Dependencies

- Story 10.4 — transaction categorization.

## References

- Epic — [Intelligent Accounting Reconciliation MCP Platform](../../epics/epic-10-reconciliation.md), Objectives 4–5
