# Story 10.3 — Implement Stage 1 Standardization: Unified Transaction Data Model

**Story Points:** 8
**Status:** Revised — new acceptance criteria (marked †) are not yet evidence-verified; original scope was Done 2026-12-15.

As a financial operations specialist,
I want invoices, bank statements, and internal ledger exports standardized into a canonical transaction schema,
so that downstream reconciliation operates on consistent, comparable data.

## Acceptance Criteria

- Standardization is part of Stage 1 (Ingestion & Standardization) per the revised epic — it no longer constitutes a separate numbered stage. †
- A unified transaction schema is defined per epic section 7: record_id, source_type (invoice | bank | ledger), source_file_id, source_location, transaction_date, currency, amount, debit, credit, signed_amount, reference, description_raw, description_normalized, source_attributes, extraction metadata, validation status. †
- Invoice records are mapped into the unified schema, preserving type-specific fields (invoice number, customer/vendor, due date, line items, taxes) in source_attributes. †
- Bank statement records are mapped into the unified schema.
- Internal ledger records are mapped into the unified schema.
- Column-mapping configuration supports varied invoice, bank, and ledger export formats. †
- Dates are normalized to ISO 8601; currencies to ISO 4217 codes. †
- Amounts are held as fixed-point decimals at the currency's minor-unit precision — never binary floating point. †
- Descriptions are trimmed and whitespace-collapsed; original text is preserved alongside as description_raw. †
- Bank and ledger sources use opposite debit/credit conventions: each record keeps the source's own debit and credit as stated, plus a signed_amount from a single declared perspective (positive = money in); the conversion rule applied per source is recorded in extraction metadata. This is normalization only — no matching. †
- No currency conversion is performed; records whose currency differs from the file's or account's declared currency are flagged. †
- Malformed or invalid records are rejected from the datasets and listed in the ingestion report with a reason and source location — never silently dropped. †
- Suspected duplicates are flagged and kept with a shared duplicate-group ID; they are not removed. †
- Validation identifies missing fields, duplicate records, malformed transactions, inconsistent currencies, and invalid amounts. †
- Standardization output is persisted and retrievable by dataset identifier.
- If any of the three source groups is missing or empty, the run does not proceed — needs_input is returned. †
- Re-running Stage 1 on the same files and configuration produces identical datasets (deterministic). †
- Unit tests cover mapping variations, sign/debit-credit normalization, decimal precision, duplicate flagging, rejection reporting, and determinism. †

## Dependencies

- Story 10.2 — file ingestion.

## References

- Epic — [Intelligent Accounting Reconciliation MCP Platform](../../epics/epic-10-reconciliation.md), Objective 2
