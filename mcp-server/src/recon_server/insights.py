"""Stage 5 (automatic portion) — AI-powered insights, advisory only.

Insights are generated from reconciliation evidence, clearly labeled
ADVISORY, and never mutate datasets, matches or journal entries. Every
explanation cites the record ids it derives from. Insight generation runs
inside the one-shot reconcile run — it is internal, never an MCP tool.
"""

from __future__ import annotations

from decimal import Decimal
from typing import Any

ADVISORY_LABEL = "ADVISORY — generated analysis, not authoritative; deterministic reconciliation results govern"


def generate_insights(result: dict[str, Any], run_id: str) -> dict[str, Any]:
    explanations: list[dict[str, Any]] = []

    for dup in result["duplicates"]:
        explanations.append({
            "category": "duplicate_payment",
            "severity": "high",
            "transaction_refs": [dup["record_id"]],
            "explanation": (
                f"Record `{dup['record_id']}` for {dup['amount']} {dup['currency']} on {dup['date']} "
                f"shares amount, date and reference '{dup.get('reference', '')}' with other record(s) in "
                f"duplicate group {dup['duplicate_group_id']}. If both represent real postings, one payment "
                "may have been executed twice — confirm with the counterparty before posting."
            ),
            "suggested_action": "Investigate for double payment; consider recovery or reversal of one entry.",
        })

    for item in result["unmatched_bank"]:
        if Decimal(item["signed_amount"]) < 0:
            explanations.append({
                "category": "unrecorded_outflow",
                "severity": "medium",
                "transaction_refs": [item["record_id"]],
                "explanation": (
                    f"The bank shows an outflow of {item['amount']} {item['currency']} on {item['date']} "
                    f"('{item.get('description', '')}') with no ledger entry. Common causes: "
                    "bank fees, direct debits, or payments recorded in the wrong period."
                ),
                "suggested_action": "Verify the counterparty and book an adjusting journal entry if legitimate.",
            })
        else:
            explanations.append({
                "category": "deposit_in_transit",
                "severity": "low",
                "transaction_refs": [item["record_id"]],
                "explanation": (
                    f"A bank credit of {item['amount']} {item['currency']} on {item['date']} has no ledger match. "
                    "If the receipt was recorded in a different period, this is a timing difference; "
                    "otherwise the ledger may be missing a receipt entry."
                ),
                "suggested_action": "Confirm whether the receipt is recorded in another period; otherwise book it.",
            })

    for item in result["unmatched_ledger"]:
        is_payment = Decimal(item["signed_amount"]) < 0
        explanations.append({
            "category": "uncleared_ledger_item",
            "severity": "medium" if is_payment else "low",
            "transaction_refs": [item["record_id"]],
            "explanation": (
                f"Ledger entry of {item['amount']} {item['currency']} on {item['date']} "
                f"('{item.get('description', '')}') has not cleared the bank. "
                + (
                    "As a payment, it is a candidate outstanding check — confirm it was issued."
                    if is_payment
                    else "As a receipt, confirm whether the deposit has been made."
                )
            ),
            "suggested_action": "Verify with the bank whether the item cleared after the statement date.",
        })

    for item in result["unmatched_invoices"]:
        explanations.append({
            "category": "unsettled_invoice",
            "severity": "medium",
            "transaction_refs": [item["record_id"]],
            "explanation": (
                f"Invoice of {item['amount']} {item['currency']} dated {item['date']} "
                f"('{item.get('description', '')}', ref {item.get('reference', 'n/a')}) has no matching "
                "bank settlement. The customer payment may be outstanding, partially paid, or "
                "recorded under a different reference."
            ),
            "suggested_action": "Follow up on the open receivable or locate the settlement under another reference.",
        })

    td = result["timing_differences"]
    aggregate: list[str] = []
    if td:
        max_gap = max(m["date_gap_days"] for m in td)
        aggregate.append(
            f"{len(td)} matched pair(s) posted on different dates (max gap {max_gap} day(s)) — "
            "typical clearing lag, no action needed unless gaps grow."
        )
    dup_total = sum(Decimal(d["amount"]) for d in result["duplicates"])
    if dup_total:
        aggregate.append(f"Total exposure from potential duplicate payments: {dup_total}.")
    unrec = [i for i in result["unmatched_bank"] if Decimal(i["signed_amount"]) < 0]
    if unrec:
        total = sum(Decimal(i["amount"]) for i in unrec)
        aggregate.append(
            f"{len(unrec)} unrecorded bank outflow(s) totaling {total} — ledger cash is likely overstated."
        )
    unsettled = result["unmatched_invoices"]
    if unsettled:
        total = sum(Decimal(i["amount"]) for i in unsettled)
        aggregate.append(f"{len(unsettled)} unsettled invoice(s) totaling {total} — review open receivables.")
    if not aggregate:
        aggregate.append("No significant exception patterns detected; reconciliation is clean.")

    return {
        "label": ADVISORY_LABEL,
        "run_id": run_id,
        "aggregate_insights": aggregate,
        "exception_explanations": explanations,
        "counts": {
            "high_severity": sum(1 for e in explanations if e["severity"] == "high"),
            "medium_severity": sum(1 for e in explanations if e["severity"] == "medium"),
            "low_severity": sum(1 for e in explanations if e["severity"] == "low"),
        },
    }
