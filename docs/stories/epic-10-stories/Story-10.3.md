# Story 10.3 — Implement Stage 2: Transaction Standardization

**Story Points:** 8
**Status:** Done

As a financial operations specialist,
I want bank statements and internal ledger exports standardized into a canonical transaction schema,
so that downstream reconciliation operates on consistent, comparable data.

## Acceptance Criteria

- A canonical transaction schema is defined (date, amount, direction, reference, description, source account).
- Bank statement records are mapped into the canonical schema.
- Internal ledger records are mapped into the canonical schema.
- Column-mapping configuration supports varied bank and ledger export formats.
- Amount sign conventions are normalized across sources.
- Dates are normalized to a single canonical format.
- Records that fail standardization are quarantined with reasons, not silently dropped.
- Standardization output is persisted and retrievable by dataset identifier.
- Unit tests cover mapping variations, sign normalization, and quarantine behavior.

## Dependencies

- Story 10.2 — file ingestion.

## References

- Epic — [Intelligent Accounting Reconciliation MCP Platform](../../epics/epic-10-reconcilliation.md), Objective 2
