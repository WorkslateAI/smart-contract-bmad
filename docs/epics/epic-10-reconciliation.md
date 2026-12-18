# EPIC-10: Intelligent Accounting Reconciliation MCP Platform

**Epic ID:** epic-10-reconciliation
**Epic Name:** AI-Powered Five-Stage Accounting Reconciliation
**Priority:** P0 – Critical
**Status:** Scope revised 2026-12-16. The previous scope was marked Done on 2026-12-15 (all 10 stories evidence-verified; outstanding owner decisions resolved as not required). The revisions in sections 4–10 are not yet evidence-verified.
**Business Domain:** Accounting / Financial Operations / Banking
**Primary AI Client:** Claude (MCP Client)
**Backend:** Python MCP Server
**Integration Protocol:** Model Context Protocol (MCP)

# 1. Business Vision

Build an intelligent, reusable accounting reconciliation platform that enables accountants and financial operations specialists to reconcile customer invoices, bank statements and internal accounting ledgers using natural-language interactions through Claude.

The platform exposes its accounting capabilities through an MCP server as **a single tool, `reconcile`**. Behind that tool, Claude's request triggers a structured five-stage workflow that runs end to end in one invocation and stops only for human review and approval.

The solution ingests raw Excel, CSV and PDF files, standardizes financial transactions, categorizes transactions using the organization's chart of accounts, executes deterministic reconciliation, generates accounting reports, and provides AI-powered financial insights with mandatory human review.

The objective is to reduce manual reconciliation effort, improve financial accuracy, increase operational efficiency and establish a traceable accounting audit process.

# 2. Business Problem

Traditional reconciliation requires finance teams to manually:

- Collect customer invoices.
- Download bank statements.
- Export general ledger transactions.
- Standardize inconsistent financial data.
- Identify appropriate accounting categories.
- Compare invoices, bank transactions and ledger transactions.
- Investigate unmatched transactions.
- Identify duplicate payments.
- Calculate outstanding deposits and checks.
- Prepare adjusting journal entries.
- Generate reconciliation reports.
- Review and approve financial adjustments.

These activities are repetitive, time-consuming and susceptible to human error.

The proposed platform introduces deterministic accounting automation combined with AI-assisted investigation and human-controlled financial decisions.

# 3. Business Objectives

1. Automate ingestion and preparation of raw financial files (XLSX, CSV and PDF).
2. Standardize customer invoices, bank statements and internal ledger exports.
3. Automate transaction categorization using a configurable chart of accounts.
4. Implement deterministic cross-source reconciliation across invoices, bank statements and ledger transactions.
5. Identify matched, unmatched, duplicate and timing-difference transactions.
6. Generate structured accounting reconciliation reports.
7. Produce proposed adjusting journal entries.
8. Provide AI-powered financial insights and exception explanations.
9. Introduce human review and approval for financial decisions.
10. Expose all capabilities through a reusable MCP server with a single external tool, `reconcile`.
11. Enable Claude and other MCP clients to interact with the reconciliation platform.
12. Execute every automated stage in one invocation, so the user's only intervention after supplying inputs is review and approval.

---

# 4. Key Characteristics

| Characteristic | Description |
|---|---|
| **Single external tool** | MCP clients see exactly one tool, `reconcile`. Stages, parsers and skills are internal and are never exposed as tools. |
| **One-shot execution** | All defined stages run back to back in one invocation. The only steps outside that run are human review and approval. |
| **Deterministic core** | Parsing, standardization, validation, categorization rules and matching are rule-based and reproducible: the same inputs and configuration give the same outputs. |
| **AI is advisory** | AI-generated insights and exception explanations never change datasets, matches or journal entries. |
| **Human-controlled decisions** | No proposed adjusting entry is approved without an explicit human decision recorded against it. |
| **Source-preserving** | Original files are never modified. Every record traces back to a file and a location within it. |
| **Auditable** | Each run keeps file references, extraction metadata, processing history and decisions with timestamps. |
| **Composable internally** | Each stage is implemented as a reusable BMAD skill, so stages can be developed, tested and reused independently of the MCP surface. |

# 5. MCP Interface: the `reconcile` tool

`reconcile` is the only tool the server exposes. It takes an `action` so that the human-controlled steps stay inside the same single tool.

| Action | Purpose | Runs |
|---|---|---|
| `run` (default) | Accept the three source groups, then execute Stages 1–5 in one invocation. | Automatic |
| `review` | Return the run's exceptions, insights and proposed adjusting entries for a human to inspect. | Read-only |
| `approve` / `reject` | Record a named human's decision on one or more proposed entries. | Human gate |

### Input (`run`)

```json
{
  "action": "run",
  "invoices": ["<file reference>", "..."],
  "bank_statements": ["<file reference>", "..."],
  "ledger_transactions": ["<file reference>", "..."],
  "options": { "chart_of_accounts": "<reference, optional>" }
}
```

- Each group accepts multiple files in XLSX, CSV or PDF format.
- The client states which group each file belongs to. The platform does not guess a file's category; it checks the content against the declared category during validation.

### Responses

| `status` | Meaning |
|---|---|
| `needs_input` | One or more of the three source groups is missing or empty. The response lists what is missing so the client can ask the user. No stage runs. |
| `pending_review` | Stages 1–5 completed. The response carries the run ID, the ingestion report, reconciliation results, reports, insights and the proposed entries awaiting review. |
| `failed` | A stage could not complete (see section 8). The response names the stage and returns the outputs of the stages that did complete. |
| `approved` / `rejected` / `partially_reviewed` | State after review decisions are recorded. |

### Human-gate rules

- `approve` and `reject` require the run ID, the reviewer's identity and a decision per entry, with an optional comment.
- Claude may present entries and collect decisions, but it must obtain each decision from the human. It does not approve on its own.
- Entries without a recorded decision remain pending.
- Every decision is written to the audit trail with a timestamp.

# 6. Workflow: five stages, one invocation

| # | Stage | Execution | Output |
|---|---|---|---|
| 1 | **Ingestion & Standardization** (specified in section 7) | Automatic | Unified JSON datasets, ingestion report |
| 2 | **Categorization** against the configurable chart of accounts | Automatic | Categorized transactions |
| 3 | **Deterministic Reconciliation** across invoices, bank statements and ledger | Automatic | Matched, unmatched, duplicate and timing-difference sets |
| 4 | **Reporting & Proposed Adjusting Entries** | Automatic | Reconciliation reports, proposed journal entries |
| 5 | **AI Insights, then Human Review & Approval** | Insights automatic; review and approval by a human | Exception explanations, financial insights, recorded decisions |

> The stage list above is derived from the objectives in section 3. Confirm it against the stage definitions in the individual stories before implementation.

Stages 1–4 and the insight generation in Stage 5 run without pausing. Only review and approval happen outside the run, through `reconcile` with `action: review` and `action: approve`.

# 7. Stage 1: Ingestion & Standardization

### Objective

Develop the first-stage reconciliation skill to ingest customer invoices, bank statements, and internal ledger transaction files, preparing a unified dataset for cross-source reconciliation in subsequent stages.

The proposed skill name is `bmad-reconcile-ingest`. It is an internal capability invoked by `reconcile`; it is not an MCP tool.

### Inputs

The stage obtains three source groups from the user: **customer invoices**, **bank statements** and **internal ledger transactions**. Each group may hold multiple files, and files can mix XLSX, CSV and PDF. If any group is missing, the `reconcile` tool returns `needs_input` rather than continuing with partial data.

### Requirements

1. **Multi-Source Ingestion:** Accept multiple customer-provided invoices, bank statements, and internal ledger exports in XLSX, CSV, and PDF formats.

2. **Data Extraction:**
   - **Invoices:** invoice number, customer/vendor, invoice date, due date, currency, line items, taxes, and total amount.
   - **Bank Statements:** transaction date, description, debit, credit, transaction amount, currency, reference number, and account details.
   - **Ledger Transactions:** journal ID, account number, transaction date, debit, credit, account description, reference number, and transaction amount.

3. **Data Standardization:** Normalize column headers, date formats, currencies, numerical precision, and transaction descriptions across all sources.
   - Dates are written as ISO 8601; currencies as ISO 4217 codes.
   - Amounts are held as fixed-point decimals at the currency's minor-unit precision, never as binary floating point.
   - Descriptions are trimmed and whitespace-collapsed; the original text is kept alongside.
   - Bank and ledger sources use opposite debit/credit conventions for the same cash movement. Each record keeps the source's own `debit` and `credit` as stated, plus a `signed_amount` from a single declared perspective (positive means money in). The conversion rule applied to each source is recorded in the extraction metadata. This is a normalization step only; it does not match anything.

4. **Data Validation:** Identify missing fields, duplicate records, malformed transactions, inconsistent currencies, and invalid amounts.
   - Malformed or invalid records are **rejected** from the datasets, listed in the ingestion report with a reason and source location.
   - Suspected duplicates are **flagged and kept**, with a shared duplicate-group ID. They are not removed, because identifying duplicate payments is an objective of the epic and later stages need them.
   - Values read from PDFs carry an extraction confidence, and low-confidence values are flagged for the reviewer instead of being accepted silently.

5. **Unified Data Model:** Map extracted records into a standardized financial transaction structure while preserving source-specific attributes.

6. **Auditability:** Maintain original file references, source identifiers, extraction metadata, and processing history.

7. **Output Generation:** Produce structured JSON datasets categorized into:
   - Customer Invoices
   - Bank Transactions
   - Ledger Transactions

8. **Ingestion Reporting:** Generate a summary of processed files, extracted records, validation errors, and rejected transactions.

### Unified record (illustrative)

```json
{
  "record_id": "<stable ID within the run>",
  "source_type": "invoice | bank | ledger",
  "source_file_id": "<file reference>",
  "source_location": { "sheet": "...", "row": 0, "page": 0 },
  "transaction_date": "YYYY-MM-DD",
  "currency": "ISO 4217",
  "amount": "decimal string",
  "debit": "decimal string or null",
  "credit": "decimal string or null",
  "signed_amount": "decimal string",
  "reference": "...",
  "description_raw": "...",
  "description_normalized": "...",
  "source_attributes": { "...": "type-specific fields: invoice number, line items, taxes, journal ID, account number, and so on" },
  "extraction": { "method": "xlsx | csv | pdf", "confidence": 1.0 },
  "validation": { "status": "valid | flagged", "issues": [] }
}
```

### Acceptance Criteria

- Support XLSX, CSV, and PDF formats.
- Process multiple files from different financial sources.
- Preserve original source data without modification.
- Maintain traceability to individual documents and transactions.
- Do not perform reconciliation or assume transaction matches at this stage.
- Produce standardized datasets ready for downstream cross-source comparison.
- Return `needs_input` when any of the three source groups is missing.
- Every rejected record appears in the ingestion report with a reason and its source location.
- Re-running Stage 1 on the same files and configuration produces identical datasets.

### Deliverable

A reusable BMAD ingestion skill that establishes a unified financial data foundation for subsequent stages of invoice, bank statement, and ledger reconciliation.

# 8. Run-Level Behaviour

- **Halting.** A source group with no valid records after Stage 1 halts the run with `failed`, naming the group. Rejected individual records do not halt the run; they are reported and excluded.
- **Stage failure.** A failure in any stage stops the run at that stage and returns the completed stages' outputs. Later stages are not run on incomplete data.
- **Audit trail.** Each run records its run ID, the file references, extraction metadata, per-stage processing history and every review decision, each with a timestamp.
- **Determinism.** Stages 1–4 are reproducible from the same inputs and configuration. Only the AI-generated text in Stage 5 may vary between runs.

# 9. Epic-Level Acceptance Criteria

1. The MCP server lists exactly one tool, `reconcile`.
2. A single `reconcile` call with `action: run` executes Stages 1–5 without further input and returns `pending_review`.
3. A `run` call with a missing source group returns `needs_input` and executes no stage.
4. No proposed adjusting entry reaches `approved` without a recorded human decision that names the reviewer.
5. AI-generated insights cannot alter datasets, matches or proposed entries.
6. Original input files are unmodified after a run.
7. Every record in every output can be traced to a source file and location.

# 10. Story Impact and Open Questions

### Story alignment

The story list for this epic was not in the file provided, so the changes below are expressed as deltas to reconcile against the existing Stories 10.1–10.10:

- **Stage 1 ingestion skill:** add or extend a story for `bmad-reconcile-ingest`, covering the invoice source and PDF support.
- **Single-tool surface:** add or extend a story for the `reconcile` tool, its actions and its responses (section 5), and remove any other tools from the server's listing.
- **One-shot orchestration:** add or extend a story for running Stages 1–5 in one invocation, with the halting rules in section 8.
- **Review and approve gate:** align the existing review story with the `review`, `approve` and `reject` actions and the human-gate rules.
- **Stage 3 scope:** update the reconciliation story so it compares across invoices, bank statements and ledger rather than bank against ledger only.

### Assumptions to confirm

1. PDFs are text-based. Scanned or image-only PDFs are rejected with a reason unless an OCR approach is decided.
2. Stage 1 performs no currency conversion. Records whose currency differs from the file's or account's declared currency are flagged.
3. Approval marks proposed entries as approved. The platform does not post entries to any ledger.
4. Files reach the server as references (paths or URIs) that the server can read; how the client uploads files is a transport decision outside this epic.
