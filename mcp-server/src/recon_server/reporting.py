"""Stage 5 — Reconciliation reporting and proposed adjusting journal entries."""

from __future__ import annotations

import uuid
from typing import Any

from .models import JournalEntry, JournalEntryStatus
from .storage import ArtifactStore


def generate_report(
    store: ArtifactStore,
    run_id: str,
    beginning_balance: float = 0.0,
    cash_account_code: str = "1000",
    expense_account_code: str = "6900",
) -> dict[str, Any]:
    """Generate a structured reconciliation report plus PROPOSED adjusting journal entries.

    Journal entries are always created in PROPOSED status — they can never be
    exported as final without human approval (see review module).
    """
    run = store.get_run(run_id)
    result = run.get("result")
    if result is None:
        raise ValueError(f"run {run_id} has no reconciliation result")

    summary = result["summary"]
    out_dep_total = summary["outstanding_deposits_total"]
    out_chk_total = summary["outstanding_checks_total"]

    # Adjusted bank balance computation: bank balance + deposits in transit - outstanding checks
    adjusted_bank = round(beginning_balance + out_dep_total - out_chk_total, 2)

    journal_entries: list[JournalEntry] = []

    def add_entry(entry_type: str, lines: list[dict[str, Any]], justification: str, refs: list[str]) -> None:
        entry = JournalEntry(
            entry_id=f"je-{uuid.uuid4().hex[:10]}",
            status=JournalEntryStatus.PROPOSED,
            entry_type=entry_type,
            lines=lines,
            justification=justification,
            transaction_refs=refs,
        )
        store.put_journal_entry(entry)
        journal_entries.append(entry)

    # Bank-side items present in bank but missing in ledger require ledger adjustments.
    for item in result["unmatched_bank"]:
        if item["direction"] == "debit":
            # money left the bank but no ledger entry — record expense/payment
            add_entry(
                "bank_unrecorded_payment",
                [
                    {"account": expense_account_code, "debit": item["amount"], "credit": 0.0,
                     "memo": f"Unrecorded bank payment: {item.get('description', '')}"},
                    {"account": cash_account_code, "debit": 0.0, "credit": item["amount"],
                     "memo": "Cash reduction per bank statement"},
                ],
                f"Bank statement shows payment of {item['amount']:.2f} on {item['date']} "
                f"(ref {item.get('reference', 'n/a')}) with no corresponding ledger entry.",
                [item["transaction_id"]],
            )

    for item in result["unmatched_ledger"]:
        if item["direction"] == "credit":
            # ledger shows receipt not yet in bank — informational entry, deposit in transit
            add_entry(
                "deposit_in_transit",
                [
                    {"account": cash_account_code, "debit": item["amount"], "credit": 0.0,
                     "memo": f"Deposit in transit: {item.get('description', '')}"},
                    {"account": expense_account_code, "debit": 0.0, "credit": item["amount"],
                     "memo": "Offset pending bank clearance"},
                ],
                f"Ledger records receipt of {item['amount']:.2f} on {item['date']} not yet "
                f"appearing on the bank statement.",
                [item["transaction_id"]],
            )

    report_json: dict[str, Any] = {
        "run_id": run_id,
        "created_at": run["created_at"],
        "parameters": result["parameters"],
        "balances": {
            "beginning_balance": beginning_balance,
            "outstanding_deposits_total": out_dep_total,
            "outstanding_checks_total": out_chk_total,
            "adjusted_bank_balance": adjusted_bank,
        },
        "summary": summary,
        "matched": result["matched"],
        "exceptions": {
            "unmatched_bank": result["unmatched_bank"],
            "unmatched_ledger": result["unmatched_ledger"],
            "duplicates": result["duplicates"],
            "timing_differences": result["timing_differences"],
        },
        "proposed_journal_entries": [e.to_dict() for e in journal_entries],
    }

    store.put_artifact(run["bank_dataset"], "report", report_json)
    store.audit.record(
        "report_generated",
        run_id=run_id,
        journal_entry_count=len(journal_entries),
    )

    markdown = render_markdown_report(report_json)
    report_json["markdown"] = markdown
    return report_json


def render_markdown_report(report: dict[str, Any]) -> str:
    s = report["summary"]
    b = report["balances"]
    lines = [
        f"# Bank Reconciliation Report — Run `{report['run_id']}`",
        "",
        f"Generated: {report['created_at']}",
        "",
        "## Balances",
        "",
        f"- Beginning balance: {b['beginning_balance']:.2f}",
        f"- Add: outstanding deposits (in transit): {b['outstanding_deposits_total']:.2f}",
        f"- Less: outstanding checks: {b['outstanding_checks_total']:.2f}",
        f"- **Adjusted bank balance: {b['adjusted_bank_balance']:.2f}**",
        "",
        "## Summary",
        "",
        f"- Bank transactions: {s['bank_transaction_count']}",
        f"- Ledger transactions: {s['ledger_transaction_count']}",
        f"- Matched: {s['matched_count']}",
        f"- Unmatched bank items: {s['unmatched_bank_count']}",
        f"- Unmatched ledger items: {s['unmatched_ledger_count']}",
        f"- Duplicates flagged: {s['duplicate_count']}",
        f"- Timing differences: {s['timing_difference_count']}",
        "",
        "## Exceptions",
        "",
    ]
    for section, items in report["exceptions"].items():
        lines.append(f"### {section.replace('_', ' ').title()} ({len(items)})")
        lines.append("")
        if items:
            for it in items[:50]:
                tid = it.get("transaction_id", it.get("bank_transaction_id", ""))
                lines.append(
                    f"- `{tid}` — {it.get('date', it.get('bank_date', ''))} — "
                    f"{it.get('amount', 0):.2f} — {it.get('description', '')}"
                )
        else:
            lines.append("- None")
        lines.append("")
    lines.append("## Proposed Adjusting Journal Entries")
    lines.append("")
    if report["proposed_journal_entries"]:
        for je in report["proposed_journal_entries"]:
            lines.append(f"### `{je['entry_id']}` — {je['entry_type']} [{je['status']}]")
            lines.append("")
            lines.append(je["justification"])
            lines.append("")
            for line in je["lines"]:
                lines.append(
                    f"- {line['account']}: debit {line['debit']:.2f} / credit {line['credit']:.2f} — {line['memo']}"
                )
            lines.append("")
    else:
        lines.append("- None required")
        lines.append("")
    lines.append("---")
    lines.append("*Journal entries are PROPOSED and require human approval before posting.*")
    return "\n".join(lines)
