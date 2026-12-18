# Story 10.2 — Implement Stage 1 Ingestion: Multi-Source File Intake (XLSX/CSV/PDF) — bmad-reconcile-ingest

**Story Points:** 8 (revised from 5, 2026-12-16 — added invoice source and PDF support)
**Status:** Revised — new acceptance criteria (marked †) are not yet evidence-verified; original scope was Done 2026-12-15.

As a financial operations specialist,
I want the platform to ingest raw XLSX, CSV, and PDF files containing customer invoices, bank statements, and ledger exports,
so that financial data enters the reconciliation pipeline without manual preparation.

## Acceptance Criteria

- Ingestion is implemented as the internal reusable BMAD skill `bmad-reconcile-ingest`; it is not an MCP tool. †
- Accepts Excel (.xlsx, .xls), CSV, and PDF file inputs. † (PDF support new)
- Accepts all three source groups: customer invoices, bank statements, and internal ledger transactions; each group may hold multiple files in mixed formats. †
- The client declares which group each file belongs to; the platform never guesses a file's category and checks content against the declared category during validation. †
- Files are parsed into raw transaction records preserving all original columns.
- Malformed or unreadable files produce structured error responses.
- Encoding, delimiter, and date-format variations are detected and handled.
- Values read from PDFs carry an extraction confidence; low-confidence values are flagged for the reviewer, never silently accepted. †
- Text-based PDFs only: scanned or image-only PDFs are rejected with a reason unless an OCR approach is decided. †
- Original input files are never modified. †
- Ingested datasets receive a unique identifier for downstream pipeline stages.
- File metadata (source file reference, source location — sheet/row/page — row count, ingestion timestamp) is captured for audit. †
- Unit tests cover valid files, malformed files, edge-case formats, PDF extraction confidence, and multi-file mixed-format groups. †

## Dependencies

- Story 10.1 — MCP server foundation.

## References

- Epic — [Intelligent Accounting Reconciliation MCP Platform](../../epics/epic-10-reconciliation.md), Objective 1
