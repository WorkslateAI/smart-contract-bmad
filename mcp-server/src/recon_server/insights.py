"""AI-powered financial insights and exception explanations (advisory only).

Insights are generated deterministically from reconciliation evidence and are
clearly labeled as ADVISORY. They never mutate reconciliation results or
journal entries. Every explanation cites the transaction ids it derives from.
"""

from __future__ import annotations

from typing import Any

from .storage import ArtifactStore

ADVISORY_LABEL = "ADVISORY — generated analysis, not authoritative; deterministic reconciliation results govern"


def generate_insights(store: ArtifactStore, run_id: str) -> dict[str, Any]:
    run = store.get_run(run_id)
    result = run.get("result")
    if result is None:
        raise ValueError(f"run {run_id} has no reconciliation result")

    explanations: list[dict[str, Any]] = []

    # Duplicates — highest financial risk
    for dup in result["duplicates"]:
        explanations.append(
            {
                "category": "duplicate_payment",
                "severity": "high",
                "transaction_refs": [dup["transaction_id"], dup["duplicate_of"]],
                "explanation": (
                    f"Transaction `{dup['transaction_id']}` for {dup['amount']:.2f} on {dup['date']} "
                    f"appears to duplicate `{dup['duplicate_of']}` (same amount, date, and reference "
                    f"'{dup.get('reference', '')}'). If both represent real postings, one payment may "
                    "have been executed twice — recommend confirming with the counterparty before posting."
                ),
                "suggested_action": "Investigate for double payment; consider recovery or reversal of one entry.",
            }
        )

    # Unmatched bank debits — unrecorded outflows
    for item in result["unmatched_bank"]:
        if item["direction"] == "debit":
            explanations.append(
                {
                    "category": "unrecorded_outflow",
                    "severity": "medium",
                    "transaction_refs": [item["transaction_id"]],
                    "explanation": (
                        f"The bank shows an outflow of {item['amount']:.2f} on {item['date']} "
                        f"('{item.get('description', '')}') with no ledger entry. Common causes: "
                        "bank fees, direct debits, or payments recorded in the wrong period."
                    ),
                    "suggested_action": "Verify the counterparty and book an adjusting journal entry if legitimate.",
                }
            )
        else:
            explanations.append(
                {
                    "category": "deposit_in_transit",
                    "severity": "low",
                    "transaction_refs": [item["transaction_id"]],
                    "explanation": (
                        f"A bank credit of {item['amount']:.2f} on {item['date']} has no ledger match. "
                        "If the receipt was recorded in a different period, this is a timing difference; "
                        "otherwise the ledger may be missing a receipt entry."
                    ),
                    "suggested_action": "Confirm whether the receipt is recorded in another period; otherwise book it.",
                }
            )

    for item in result["unmatched_ledger"]:
        explanations.append(
            {
                "category": "uncleared_ledger_item",
                "severity": "medium" if item["direction"] == "debit" else "low",
                "transaction_refs": [item["transaction_id"]],
                "explanation": (
                    f"Ledger entry of {item['amount']:.2f} on {item['date']} "
                    f"('{item.get('description', '')}') has not cleared the bank. "
                    + (
                        "As a payment, it is a candidate outstanding check — confirm it was issued."
                        if item["direction"] == "debit"
                        else "As a receipt, confirm whether the deposit has been made."
                    )
                ),
                "suggested_action": "Verify with the bank whether the item cleared after the statement date.",
            }
        )

    # Timing differences aggregate insight
    td = result["timing_differences"]
    aggregate: list[str] = []
    if td:
        max_gap = max(m["date_gap_days"] for m in td)
        aggregate.append(
            f"{len(td)} matched pair(s) posted on different dates (max gap {max_gap} day(s)) — "
            "typical clearing lag, no action needed unless gaps grow."
        )
    dup_total = sum(d["amount"] for d in result["duplicates"])
    if dup_total:
        aggregate.append(f"Total exposure from potential duplicate payments: {dup_total:.2f}.")
    unrec = [i for i in result["unmatched_bank"] if i["direction"] == "debit"]
    if unrec:
        total = sum(i["amount"] for i in unrec)
        aggregate.append(
            f"{len(unrec)} unrecorded bank outflow(s) totaling {total:.2f} — ledger cash is likely overstated."
        )
    if not aggregate:
        aggregate.append("No significant exception patterns detected; reconciliation is clean.")

    insight_record = {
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

    # Persist alongside the run for audit — never mutates the result itself.
    run["insights"] = insight_record
    store.audit.record(
        "insights_generated",
        run_id=run_id,
        explanation_count=len(explanations),
    )
    return insight_record
