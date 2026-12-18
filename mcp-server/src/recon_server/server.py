"""MCP server exposing exactly one tool: reconcile.

The tool takes an action so the human-controlled steps stay inside the same
single tool. Stages, parsers and skills are internal and never exposed.

Actions:
  run (default) — accept the three source groups, execute Stages 1–5 in one
                  invocation, return pending_review with the run id
  review        — read-only view of a run's exceptions, insights and
                  proposed entries for a human to inspect
  approve       — record a named human's approval of one or more entries
  reject        — record a named human's rejection with reasons

IMPORTANT for MCP clients (Claude): you may present entries and collect
decisions, but every decision must come from the human. Never approve on
your own — the reviewer parameter must name the human decision-maker.
"""

from __future__ import annotations

import json
import logging
from decimal import Decimal
from typing import Annotated, Any

from fastmcp import FastMCP
from pydantic import BeforeValidator, Field

from . import categorization, ingestion, insights, reconciliation, reporting, review, standardization
from .storage import ArtifactStore

logger = logging.getLogger("recon_server")

SCHEMA_VERSION = "2.0"

store = ArtifactStore()
mcp = FastMCP(
    name="reconciliation-server",
    instructions=(
        "AI-powered five-stage accounting reconciliation. Exactly one tool: reconcile. "
        "Workflow: reconcile(action='run', invoices=[...], bank_statements=[...], ledger_transactions=[...]) "
        "executes all stages in one invocation and returns pending_review with a run_id. "
        "Then reconcile(action='review', run_id=...) shows exceptions and proposed entries, and "
        "reconcile(action='approve'|'reject', run_id=..., reviewer=<human name>, decisions=[...]) records "
        "the human's decisions. Never approve autonomously — every decision requires the human's explicit choice."
    ),
)

SOURCE_GROUPS = ("invoices", "bank_statements", "ledger_transactions")
GROUP_KINDS = {"invoices": "invoice", "bank_statements": "bank", "ledger_transactions": "ledger"}


def _coerce_string_list(value: Any) -> Any:
    """Convert a single reference — or a JSON-array string — to a list while
    keeping the public MCP schema strictly an array of strings."""
    if value is None:
        return []
    if isinstance(value, str):
        stripped = value.strip()
        if stripped.startswith("["):
            try:
                decoded = json.loads(stripped)
            except json.JSONDecodeError:
                decoded = None
            if isinstance(decoded, list):
                return decoded
        return [value]
    if isinstance(value, tuple):
        return list(value)
    return value


def _coerce_optional_object(value: Any) -> Any:
    """Convert a JSON object string to an object for internal validation."""
    if isinstance(value, str):
        try:
            return json.loads(value)
        except json.JSONDecodeError:
            return value
    return value


def _coerce_decision_list(value: Any) -> Any:
    """Convert one decision object — or a JSON representation — to a list."""
    value = _coerce_optional_object(value)
    if value is None:
        return []
    if isinstance(value, dict):
        return [value]
    if isinstance(value, tuple):
        return list(value)
    return value


StringList = Annotated[list[str], BeforeValidator(_coerce_string_list)]
OptionsInput = Annotated[dict[str, Any] | None, BeforeValidator(_coerce_optional_object)]
DecisionList = Annotated[list[dict[str, Any]] | None, BeforeValidator(_coerce_decision_list)]


def _input_validation_error(errors: list[dict[str, Any]]) -> dict[str, Any]:
    details = "; ".join(f"{error['field']}: {error['error']}" for error in errors)
    return {
        "status": "invalid_input",
        "error": True,
        "type": "InputValidationError",
        "message": f"Invalid reconcile input - {details}",
        "validation_errors": errors,
    }


def _validate_reference_values(
    invoices: Any,
    bank_statements: Any,
    ledger_transactions: Any,
) -> tuple[dict[str, list[str]], list[dict[str, Any]]]:
    """Validate run input shape and file-reference existence before a run starts."""
    values = {
        "invoices": invoices,
        "bank_statements": bank_statements,
        "ledger_transactions": ledger_transactions,
    }
    normalized: dict[str, list[str]] = {}
    errors: list[dict[str, Any]] = []

    for group, value in values.items():
        refs = _coerce_string_list(value)
        if not isinstance(refs, list):
            normalized[group] = []
            errors.append({
                "group": group,
                "field": group,
                "error": f"expected an array of file reference strings; got {type(value).__name__}",
            })
            continue

        cleaned: list[str] = []
        for index, ref in enumerate(refs):
            field = f"{group}[{index}]"
            if not isinstance(ref, str):
                errors.append({
                    "group": group,
                    "field": field,
                    "error": f"expected a file reference string; got {type(ref).__name__}",
                })
                continue
            reference = ref.strip()
            if not reference:
                errors.append({"group": group, "field": field, "error": "file reference must not be empty"})
                continue

            path = None
            reason = None
            try:
                inline = ingestion.decode_inline_reference(reference)
                if inline is None:
                    path = ingestion.resolve_reference(reference)
                    if not path.exists():
                        reason = "file not found"
                    elif not path.is_file():
                        reason = "reference is not a file"
            except (OSError, ValueError, ingestion.IngestionError) as exc:
                reason = f"invalid or inaccessible file reference: {exc}"

            if reason:
                error = {"group": group, "field": field, "error": reason}
                if len(reference) <= 260:
                    error["reference"] = reference
                else:
                    error["reference"] = f"{reference[:80]}… ({len(reference)} characters)"
                if path is not None:
                    error["resolved_path"] = str(path.absolute())
                errors.append(error)
                continue
            cleaned.append(reference)
        normalized[group] = cleaned

    return normalized, errors


def _normalize_required_string(value: Any, field: str, errors: list[dict[str, Any]]) -> str | None:
    """Normalize a required string field or append a validation error."""
    if not isinstance(value, str):
        errors.append({"field": field, "error": f"expected a string; got {type(value).__name__}"})
        return None
    normalized = value.strip()
    if not normalized:
        errors.append({"field": field, "error": "must not be empty"})
        return None
    return normalized


def _normalize_action(action: Any) -> tuple[str | None, list[dict[str, Any]]]:
    errors: list[dict[str, Any]] = []
    normalized = _normalize_required_string(action, "action", errors)
    if normalized is None:
        return None, errors
    normalized = normalized.lower()
    if normalized not in {"run", "review", "approve", "reject"}:
        errors.append({
            "field": "action",
            "error": f"unknown action {normalized!r}; expected run, review, approve or reject",
        })
        return None, errors
    return normalized, errors


def _normalize_options(options: Any) -> tuple[dict[str, Any] | None, list[dict[str, Any]]]:
    """Normalize the optional options object without interpreting its keys."""
    options = _coerce_optional_object(options)
    if options is None:
        return None, []
    if not isinstance(options, dict):
        return None, [{"field": "options", "error": f"expected an object; got {type(options).__name__}"}]
    invalid_keys = [key for key in options if not isinstance(key, str)]
    if invalid_keys:
        return None, [{"field": "options", "error": "all option keys must be strings"}]
    return dict(options), []


def _normalize_decisions(decisions: Any) -> tuple[list[dict[str, Any]] | None, list[dict[str, Any]]]:
    """Normalize decision input to a list of objects and validate required shape."""
    decisions = _coerce_decision_list(decisions)
    if decisions is None:
        return None, []
    if not isinstance(decisions, list):
        return None, [{"field": "decisions", "error": f"expected an array of objects; got {type(decisions).__name__}"}]

    errors: list[dict[str, Any]] = []
    normalized: list[dict[str, Any]] = []
    for index, decision in enumerate(decisions):
        field = f"decisions[{index}]"
        if not isinstance(decision, dict):
            errors.append({"field": field, "error": f"expected an object; got {type(decision).__name__}"})
            continue
        entry_id = decision.get("entry_id")
        if not isinstance(entry_id, str) or not entry_id.strip():
            errors.append({"field": f"{field}.entry_id", "error": "required non-empty string"})
            continue
        cleaned = dict(decision)
        cleaned["entry_id"] = entry_id.strip()
        for text_field in ("comment", "reason"):
            if text_field in cleaned and cleaned[text_field] is not None and not isinstance(cleaned[text_field], str):
                errors.append({
                    "field": f"{field}.{text_field}",
                    "error": f"expected a string or null; got {type(cleaned[text_field]).__name__}",
                })
        normalized.append(cleaned)
    return normalized, errors


def _error(exc: Exception) -> dict[str, Any]:
    """Structured error payload so MCP clients can explain failures to users."""
    return {"error": True, "type": type(exc).__name__, "message": str(exc)}


def _load_chart_option(chart_option: Any) -> dict[str, Any] | None:
    """Resolve the chart_of_accounts option: an inline chart dict, or a file
    reference to a JSON document."""
    if chart_option is None:
        return None
    if isinstance(chart_option, dict):
        return chart_option
    if isinstance(chart_option, str):
        import json

        from .ingestion import read_reference

        _, content = read_reference(chart_option)
        return json.loads(content.decode("utf-8"))
    raise ValueError("chart_of_accounts must be an inline object or a file reference")


def _run_pipeline(
    invoices: list[str],
    bank_statements: list[str],
    ledger_transactions: list[str],
    options: dict[str, Any] | None,
) -> dict[str, Any]:
    """Execute Stages 1–5 in one invocation. Halting rules per run-level
    behaviour: a source group with no valid records after Stage 1 halts the
    run as failed; individually rejected records do not halt. A failure in
    any stage stops the run at that stage and returns completed outputs."""
    options = options or {}
    groups = {"invoices": invoices, "bank_statements": bank_statements, "ledger_transactions": ledger_transactions}

    missing = [name for name, refs in groups.items() if not refs]
    if missing:
        return {
            "status": "needs_input",
            "missing": missing,
            "message": f"Missing or empty source group(s): {', '.join(missing)}. "
            "Supply file references or base64 data URIs for each of invoices, bank_statements and ledger_transactions.",
        }

    run_id = store.create_run({name: list(refs) for name, refs in groups.items()})
    run = store.get_run(run_id)
    completed: dict[str, Any] = {}

    def failed(stage: str, detail: str) -> dict[str, Any]:
        store.fail_run(run_id, stage, detail)
        return {
            "status": "failed",
            "run_id": run_id,
            "failed_stage": stage,
            "detail": detail,
            "completed_stages": completed,
        }

    try:
        # ---- Stage 1: ingestion & standardization -------------------------
        chart = _load_chart_option(options.get("chart_of_accounts"))
        declared_currency = options.get("currency")
        datasets: dict[str, dict[str, Any]] = {}
        ingestion_report: dict[str, Any] = {"groups": {}, "files_processed": 0, "rejected_records": []}

        for group_name, refs in groups.items():
            kind = GROUP_KINDS[group_name]
            ingested = ingestion.ingest_group(list(refs), kind)
            if not ingested["files"]:
                return failed(
                    "stage_1_ingestion",
                    f"source group '{group_name}' produced no readable files: "
                    + "; ".join(e["reason"] for e in ingested["file_errors"] or [{"reason": "no files"}]),
                )
            std = standardization.standardize_group(
                ingested,
                declared_currency=declared_currency,
                column_mappings=options.get("column_mappings"),
            )
            datasets[kind] = std
            ingestion_report["groups"][group_name] = {
                "files": [
                    {"reference": f["reference"], "format": f["format"], "rows": f["row_count"]}
                    for f in ingested["files"]
                ],
                "file_errors": ingested["file_errors"],
                "valid_records": std["record_count"],
                "rejected_records": std["rejected_count"],
                "sign_convention": std["sign_convention"],
            }
            ingestion_report["files_processed"] += ingested["file_count"]
            ingestion_report["rejected_records"].extend(r.to_dict() for r in std["rejected"])

        # halt when any group has no valid records after Stage 1
        for group_name, kind in GROUP_KINDS.items():
            if datasets[kind]["record_count"] == 0:
                return failed(
                    "stage_1_standardization",
                    f"source group '{group_name}' has no valid records after standardization; "
                    "rejected records are listed in the ingestion report",
                ) | {"ingestion_report": ingestion_report}

        store.record_stage(run_id, "stage_1_ingestion_standardization", None)
        run["ingestion_report"] = ingestion_report
        store.audit.record(
            "ingestion_completed",
            run_id=run_id,
            files=ingestion_report["files_processed"],
            rejected=sum(g["rejected_records"] for g in ingestion_report["groups"].values()),
        )
        completed["stage_1"] = {
            "invoice_records": datasets["invoice"]["record_count"],
            "bank_records": datasets["bank"]["record_count"],
            "ledger_records": datasets["ledger"]["record_count"],
        }

        # ---- Stage 2: categorization --------------------------------------
        cat_summary = {}
        for kind in ("invoice", "bank", "ledger"):
            cat_summary[kind] = categorization.categorize_records(datasets[kind]["records"], chart)
        store.record_stage(run_id, "stage_2_categorization", None)
        store.audit.record(
            "categorization_completed",
            run_id=run_id,
            **{f"{k}_uncategorized": v["uncategorized_count"] for k, v in cat_summary.items()},
        )
        completed["stage_2"] = {k: {"categorized": v["categorized"], "uncategorized": v["uncategorized_count"]}
                                for k, v in cat_summary.items()}

        # ---- Stage 3: deterministic reconciliation -------------------------
        result = reconciliation.reconcile(
            datasets["invoice"]["records"],
            datasets["bank"]["records"],
            datasets["ledger"]["records"],
            date_tolerance_days=int(options.get("date_tolerance_days", 3)),
            amount_tolerance=Decimal(str(options.get("amount_tolerance", "0"))),
        )
        run["result"] = result
        store.record_stage(run_id, "stage_3_reconciliation", None)
        store.audit.record("reconciliation_completed", run_id=run_id, matched=result["summary"]["matched_count"])
        completed["stage_3"] = result["summary"]

        # ---- Stage 4: reporting & proposed journal entries -----------------
        report, entries = reporting.generate_report(
            result,
            run_id,
            run["created_at"],
            beginning_balance=Decimal(str(options.get("beginning_balance", "0"))),
            cash_account_code=str(options.get("cash_account_code", "1000")),
            expense_account_code=str(options.get("expense_account_code", "6900")),
        )
        for entry in entries:
            store.put_journal_entry(entry)
        run["report"] = report
        store.record_stage(run_id, "stage_4_reporting", None)
        store.audit.record("report_generated", run_id=run_id, journal_entry_count=len(entries))
        completed["stage_4"] = {"proposed_journal_entries": len(entries)}

        # ---- Stage 5: AI insights (automatic portion) ----------------------
        insight_record = insights.generate_insights(result, run_id)
        run["insights"] = insight_record
        store.record_stage(run_id, "stage_5_insights", None)
        store.audit.record(
            "insights_generated", run_id=run_id, explanation_count=len(insight_record["exception_explanations"])
        )
        completed["stage_5"] = {"explanations": len(insight_record["exception_explanations"])}

        run["status"] = "pending_review"
        store.audit.record("run_completed", run_id=run_id)
        return {
            "status": "pending_review",
            "run_id": run_id,
            "ingestion_report": ingestion_report,
            "summary": result["summary"],
            "report": report,
            "insights": insight_record,
            "proposed_entries": [e.to_dict() for e in entries],
            "message": "Stages 1–5 completed. Review exceptions and proposed entries with "
            "reconcile(action='review', run_id=...), then record the human's decisions with "
            "action='approve' or action='reject'. Entries without a recorded decision remain pending.",
        }
    except Exception as exc:
        logger.warning("run %s failed: %s", run_id, exc)
        stage = f"after stage {len(completed)}" if completed else "stage_1_ingestion"
        return failed(stage, str(exc))


@mcp.tool(
    description=(
        "AI-powered five-stage accounting reconciliation — the only tool this server exposes. "
        "actions: 'run' (default) executes all stages in one invocation from file references "
        "(invoices, bank_statements, ledger_transactions — XLSX, CSV or PDF paths/URIs, or inline base64 "
        "data URIs such as data:text/csv;name=bank.csv;base64,<content>; each accepts one reference string "
        "or an array of strings). Empty, non-string, or unreadable file references return "
        "invalid_input before a run starts; 'review' returns the run's exceptions, insights and proposed "
        "entries (read-only); 'approve'/'reject' record a NAMED HUMAN's per-entry decisions. "
        "You may present entries and collect decisions, but must obtain each decision from the human — "
        "never approve on your own. Entries without a recorded decision remain pending."
    )
)
def reconcile(
    action: str = "run",
    invoices: StringList = Field(default_factory=list),  # noqa: B008 — FastMCP/Pydantic parameter metadata
    bank_statements: StringList = Field(default_factory=list),  # noqa: B008 — FastMCP/Pydantic parameter metadata
    ledger_transactions: StringList = Field(default_factory=list),  # noqa: B008 — FastMCP/Pydantic parameter metadata
    options: OptionsInput = None,
    run_id: str | None = None,
    reviewer: str | None = None,
    decisions: DecisionList = None,
) -> dict[str, Any]:
    try:
        normalized_action, validation_errors = _normalize_action(action)
        if validation_errors:
            return _input_validation_error(validation_errors)

        if normalized_action == "run":
            groups, validation_errors = _validate_reference_values(invoices, bank_statements, ledger_transactions)
            normalized_options, option_errors = _normalize_options(options)
            validation_errors.extend(option_errors)
            if validation_errors:
                return _input_validation_error(validation_errors)
            return _run_pipeline(
                groups["invoices"],
                groups["bank_statements"],
                groups["ledger_transactions"],
                normalized_options,
            )

        required_errors: list[dict[str, Any]] = []
        normalized_run_id = _normalize_required_string(run_id, "run_id", required_errors)
        if required_errors or normalized_run_id is None:
            return _input_validation_error(required_errors)

        if normalized_action == "review":
            return review.review_run(store, normalized_run_id)

        normalized_reviewer = _normalize_required_string(reviewer, "reviewer", required_errors)
        normalized_decisions, decision_errors = _normalize_decisions(decisions)
        required_errors.extend(decision_errors)
        if not normalized_decisions:
            required_errors.append({"field": "decisions", "error": "required — one object per entry"})
        if required_errors or normalized_reviewer is None or normalized_decisions is None:
            return _input_validation_error(required_errors)
        return review.record_decisions(
            store,
            normalized_run_id,
            normalized_reviewer,
            normalized_decisions,
            approve=(normalized_action == "approve"),
        )
    except KeyError as exc:
        # in-memory storage: unknown or expired run/entry id — same-process constraint
        return _error(ValueError(
            f"{exc}. Runs exist only in the server process that executed them; "
            "unknown ids mean the run is in another process or the server restarted."
        ))
    except Exception as exc:
        logger.warning("reconcile action %s failed: %s", action, exc)
        return _error(exc)
