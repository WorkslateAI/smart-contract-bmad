"""MCP server exposing the five-stage reconciliation workflow as tools.

Tool inventory (call in pipeline order):
  1. ingest_file            — Stage 1: load Excel/CSV into a dataset
  2. standardize_dataset    — Stage 2: map rows into canonical transactions
  3. load_chart_of_accounts — configure the chart of accounts
  4. categorize_dataset     — Stage 3: assign accounting categories
  5. reconcile_datasets     — Stage 4: deterministic bank-to-ledger matching
  6. generate_report        — Stage 5: reconciliation report + proposed journal entries
  7. generate_insights      — advisory AI explanations for exceptions
  8. review_queue / approve_journal_entry / reject_journal_entry — human review
  9. export_approved_entries — export APPROVED journal entries only
 10. get_audit_trail        — immutable audit records
"""

from __future__ import annotations

import logging
from typing import Any

from fastmcp import FastMCP

from . import __version__, categorization, ingestion, insights, reconciliation, reporting, review, standardization
from .storage import ArtifactStore

logger = logging.getLogger("recon_server")

SCHEMA_VERSION = "1.0"

store = ArtifactStore()
mcp = FastMCP(
    name="reconciliation-server",
    instructions=(
        "Five-stage accounting reconciliation platform. Typical workflow: "
        "ingest_file (bank) + ingest_file (ledger) → standardize_dataset for both → "
        "load_chart_of_accounts + categorize_dataset for both → reconcile_datasets → "
        "generate_report → generate_insights → human review via review_queue and "
        "approve/reject_journal_entry → export_approved_entries."
    ),
)


def _error(exc: Exception) -> dict[str, Any]:
    """Structured error payload so MCP clients can explain failures to users."""
    return {"error": True, "type": type(exc).__name__, "message": str(exc)}


# ---------------------------------------------------------------- stage 1
@mcp.tool(
    description=(
        "Stage 1 — Ingest a raw bank statement or ledger export file (.xlsx or .csv, base64-encoded). "
        "Returns a dataset_id used by all downstream pipeline stages. kind must be 'bank' or 'ledger'."
    )
)
def ingest_file(filename: str, content_base64: str, kind: str) -> dict[str, Any]:
    if kind not in ("bank", "ledger"):
        return _error(ValueError("kind must be 'bank' or 'ledger'"))
    try:
        result = ingestion.ingest_file(store, filename, content_base64, kind)
        result["schema_version"] = SCHEMA_VERSION
        return result
    except Exception as exc:
        logger.warning("ingestion failed: %s", exc)
        return _error(exc)


# ---------------------------------------------------------------- stage 2
@mcp.tool(
    description=(
        "Stage 2 — Standardize an ingested dataset into canonical transactions (ISO dates, positive "
        "amounts with debit/credit direction). Optionally pass column_mapping to override automatic "
        "column detection, e.g. {'date': 'Posted Date', 'amount': 'Amt'}. Unmappable rows are quarantined."
    )
)
def standardize_dataset(dataset_id: str, source: str, column_mapping: dict[str, str] | None = None) -> dict[str, Any]:
    if source not in ("bank", "ledger"):
        return _error(ValueError("source must be 'bank' or 'ledger'"))
    try:
        return standardization.standardize_dataset(store, dataset_id, source, column_mapping)
    except Exception as exc:
        logger.warning("standardization failed: %s", exc)
        return _error(exc)


# ---------------------------------------------------------------- stage 3
@mcp.tool(
    description=(
        "Load or update a chart of accounts. Chart format: {'accounts': [{'code': '6100', 'name': "
        "'Bank Fees', 'rules': [{'contains': 'fee'}]}]}. Rules support: contains, pattern (regex), "
        "reference_prefix, min_amount, max_amount, direction. Every load is versioned for audit."
    )
)
def load_chart_of_accounts(chart_id: str, version: int, chart: dict[str, Any]) -> dict[str, Any]:
    try:
        return categorization.load_chart(store, chart_id, version, chart)
    except Exception as exc:
        return _error(exc)


@mcp.tool(
    description=(
        "Stage 3 — Categorize a standardized dataset using a loaded chart of accounts. "
        "First matching account in chart order wins (deterministic). Uncategorized items "
        "are reported as exceptions for human review."
    )
)
def categorize_dataset(dataset_id: str, chart_id: str, chart_version: int | None = None) -> dict[str, Any]:
    try:
        return categorization.categorize_dataset(store, dataset_id, chart_id, chart_version)
    except Exception as exc:
        return _error(exc)


# ---------------------------------------------------------------- stage 4
@mcp.tool(
    description=(
        "Stage 4 — Deterministic bank-to-ledger reconciliation. Matches transactions in three phases: "
        "(1) exact amount+reference, (2) exact amount+date, (3) amount/date within tolerance windows. "
        "Identifies matched, unmatched, duplicate, timing-difference items plus outstanding deposits "
        "and checks. Returns run_id for reporting. Identical inputs always produce identical results."
    )
)
def reconcile_datasets(
    bank_dataset_id: str,
    ledger_dataset_id: str,
    date_tolerance_days: int = 3,
    amount_tolerance: float = 0.0,
) -> dict[str, Any]:
    try:
        return reconciliation.reconcile(
            store, bank_dataset_id, ledger_dataset_id, date_tolerance_days, amount_tolerance
        )
    except Exception as exc:
        logger.warning("reconciliation failed: %s", exc)
        return _error(exc)


# ---------------------------------------------------------------- stage 5
@mcp.tool(
    description=(
        "Stage 5 — Generate the reconciliation report for a run: balances, matched summary, exceptions, "
        "and PROPOSED adjusting journal entries (never auto-posted). Output includes structured JSON "
        "and a Markdown rendering."
    )
)
def generate_report(
    run_id: str,
    beginning_balance: float = 0.0,
    cash_account_code: str = "1000",
    expense_account_code: str = "6900",
) -> dict[str, Any]:
    try:
        return reporting.generate_report(store, run_id, beginning_balance, cash_account_code, expense_account_code)
    except Exception as exc:
        return _error(exc)


# ---------------------------------------------------------------- insights
@mcp.tool(
    description=(
        "Generate advisory AI-powered insights and natural-language explanations for reconciliation "
        "exceptions (duplicates, unmatched items, timing differences). Output is labeled ADVISORY — "
        "deterministic reconciliation results remain authoritative. Never mutates results."
    )
)
def generate_insights(run_id: str) -> dict[str, Any]:
    try:
        return insights.generate_insights(store, run_id)
    except Exception as exc:
        return _error(exc)


# ---------------------------------------------------------------- review
@mcp.tool(
    description="List journal entries pending human review plus already-decided entries."
)
def get_review_queue() -> dict[str, Any]:
    try:
        return review.review_queue(store)
    except Exception as exc:
        return _error(exc)


@mcp.tool(
    description=(
        "Approve a PROPOSED journal entry. Requires reviewer identity; records reviewer, timestamp "
        "and comment in the immutable audit trail. Decisions are final."
    )
)
def approve_journal_entry(entry_id: str, reviewer: str, comment: str = "") -> dict[str, Any]:
    try:
        return review.approve_entry(store, entry_id, reviewer, comment)
    except Exception as exc:
        return _error(exc)


@mcp.tool(
    description=(
        "Reject a PROPOSED journal entry. Requires reviewer identity and a reason. "
        "Rejected items return for re-investigation. Decisions are final."
    )
)
def reject_journal_entry(entry_id: str, reviewer: str, reason: str) -> dict[str, Any]:
    try:
        return review.reject_entry(store, entry_id, reviewer, reason)
    except Exception as exc:
        return _error(exc)


@mcp.tool(
    description=(
        "Export journal entries for posting. ONLY approved entries are exported — proposed or "
        "rejected entries can never appear in the export."
    )
)
def export_approved_entries() -> dict[str, Any]:
    try:
        return review.export_approved_entries(store)
    except Exception as exc:
        return _error(exc)


# ---------------------------------------------------------------- audit
@mcp.tool(
    description="Query the immutable audit trail. Optionally filter by event type."
)
def get_audit_trail(event: str | None = None) -> dict[str, Any]:
    return {"records": store.audit.query(event)}


@mcp.tool(description="Server health check and version info.")
def health() -> dict[str, Any]:
    return {"status": "ok", "version": __version__, "schema_version": SCHEMA_VERSION}
