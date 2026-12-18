"""Stage 4 — Reconciliation reporting and proposed adjusting journal entries.

Journal entries are always created in PROPOSED status — never auto-posted.
Approval marks entries as approved only; the platform never posts entries
to any ledger. Entry ids are content-derived so Stage 4 stays deterministic:
the same run inputs produce the same proposed entries.
"""

from __future__ import annotations

from decimal import Decimal
from typing import Any

from .models import JournalEntry, JournalEntryStatus, decimal_str, stable_id


def generate_report(
    result: dict[str, Any],
    run_id: str,
    created_at: str,
    beginning_balance: Decimal = Decimal("0"),
    cash_account_code: str = "1000",
    expense_account_code: str = "6900",
) -> tuple[dict[str, Any], list[JournalEntry]]:
    """Generate a structured reconciliation report plus PROPOSED entries.

    Returns (report_json, journal_entries) — entries are stored by the
    caller so report generation itself stays a pure function of the run.
    """
    summary = result["summary"]
    out_dep_total = Decimal(summary["outstanding_deposits_total"])
    out_chk_total = Decimal(summary["outstanding_checks_total"])

    adjusted_bank = beginning_balance + out_dep_total - out_chk_total

    journal_entries: list[JournalEntry] = []

    def add_entry(entry_type: str, lines: list[dict[str, Any]], justification: str, refs: list[str]) -> None:
        entry_id = stable_id("je", run_id, entry_type, *refs, justification)
        journal_entries.append(JournalEntry(
            entry_id=entry_id,
            status=JournalEntryStatus.PROPOSED,
            entry_type=entry_type,
            lines=lines,
            justification=justification,
            transaction_refs=refs,
            run_id=run_id,
        ))

    # Bank-side outflows missing in ledger require ledger adjustments.
    for item in result["unmatched_bank"]:
        if Decimal(item["signed_amount"]) < 0:
            amount = item["amount"]
            add_entry(
                "bank_unrecorded_payment",
                [
                    {"account": expense_account_code, "debit": amount, "credit": "0",
                     "memo": f"Unrecorded bank payment: {item.get('description', '')}"},
                    {"account": cash_account_code, "debit": "0", "credit": amount,
                     "memo": "Cash reduction per bank statement"},
                ],
                f"Bank statement shows payment of {amount} {item['currency']} on {item['date']} "
                f"(ref {item.get('reference', 'n/a')}) with no corresponding ledger entry.",
                [item["record_id"]],
            )

    # Ledger receipts not yet in bank — deposit in transit.
    for item in result["unmatched_ledger"]:
        if Decimal(item["signed_amount"]) > 0:
            amount = item["amount"]
            add_entry(
                "deposit_in_transit",
                [
                    {"account": cash_account_code, "debit": amount, "credit": "0",
                     "memo": f"Deposit in transit: {item.get('description', '')}"},
                    {"account": expense_account_code, "debit": "0", "credit": amount,
                     "memo": "Offset pending bank clearance"},
                ],
                f"Ledger records receipt of {amount} {item['currency']} on {item['date']} not yet "
                f"appearing on the bank statement.",
                [item["record_id"]],
            )

    # Unsettled invoices — informational proposed receivable follow-up entries.
    for item in result["unmatched_invoices"]:
        amount = item["amount"]
        add_entry(
            "unsettled_invoice",
            [
                {"account": cash_account_code, "debit": "0", "credit": "0",
                 "memo": f"Invoice unsettled: {item.get('description', '')}"},
            ],
            f"Invoice of {amount} {item['currency']} dated {item['date']} "
            f"(ref {item.get('reference', 'n/a')}) has no matching bank settlement.",
            [item["record_id"]],
        )

    report_json: dict[str, Any] = {
        "run_id": run_id,
        "created_at": created_at,
        "parameters": result["parameters"],
        "balances": {
            "beginning_balance": decimal_str(beginning_balance),
            "outstanding_deposits_total": summary["outstanding_deposits_total"],
            "outstanding_checks_total": summary["outstanding_checks_total"],
            "adjusted_bank_balance": decimal_str(adjusted_bank),
        },
        "summary": summary,
        "matched": result["matched"],
        "exceptions": {
            "unmatched_invoices": result["unmatched_invoices"],
            "unmatched_bank": result["unmatched_bank"],
            "unmatched_ledger": result["unmatched_ledger"],
            "duplicates": result["duplicates"],
            "timing_differences": result["timing_differences"],
        },
        "proposed_journal_entries": [e.to_dict() for e in journal_entries],
    }
    report_json["markdown"] = render_markdown_report(report_json)
    return report_json, journal_entries


def render_markdown_report(report: dict[str, Any]) -> str:
    s = report["summary"]
    b = report["balances"]
    lines = [
        f"# Reconciliation Report — Run `{report['run_id']}`",
        "",
        f"Generated: {report['created_at']}",
        "",
        "## Balances",
        "",
        f"- Beginning balance: {b['beginning_balance']}",
        f"- Add: outstanding deposits (in transit): {b['outstanding_deposits_total']}",
        f"- Less: outstanding checks: {b['outstanding_checks_total']}",
        f"- **Adjusted bank balance: {b['adjusted_bank_balance']}**",
        "",
        "## Summary",
        "",
        f"- Invoices: {s['invoice_count']}",
        f"- Bank transactions: {s['bank_transaction_count']}",
        f"- Ledger transactions: {s['ledger_transaction_count']}",
        f"- Matched (total): {s['matched_count']} "
        f"(invoice↔bank {s['invoice_bank_matched_count']}, bank↔ledger {s['bank_ledger_matched_count']})",
        f"- Unmatched invoices: {s['unmatched_invoice_count']}",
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
                rid = it.get("record_id", it.get("invoice_record_id", it.get("bank_record_id", "")))
                lines.append(
                    f"- `{rid}` — {it.get('date', it.get('bank_date', ''))} — "
                    f"{it.get('amount', '0')} — {it.get('description', '')}"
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
                lines.append(f"- {line['account']}: debit {line['debit']} / credit {line['credit']} — {line['memo']}")
            lines.append("")
    else:
        lines.append("- None required")
        lines.append("")
    lines.append("---")
    lines.append(
        "*Journal entries are PROPOSED and require human approval. "
        "The platform never posts entries to any ledger.*"
    )
    return "\n".join(lines)
