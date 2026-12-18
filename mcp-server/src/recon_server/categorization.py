"""Stage 2 — Transaction categorization using a configurable chart of accounts.

Accounts are evaluated in chart order; the first account whose any rule
matches wins — deterministic conflict resolution. Uncategorized records are
reported as exceptions for human review.
"""

from __future__ import annotations

import re
from decimal import Decimal
from typing import Any

from .models import UnifiedRecord


def validate_chart(chart: dict[str, Any]) -> list[str]:
    """Validate chart-of-accounts structure; returns list of problems."""
    problems = []
    accounts = chart.get("accounts")
    if not isinstance(accounts, list) or not accounts:
        problems.append("chart must contain a non-empty 'accounts' list")
        return problems
    seen_codes: set[str] = set()
    for i, acct in enumerate(accounts):
        if not acct.get("code"):
            problems.append(f"account {i} missing 'code'")
        elif acct["code"] in seen_codes:
            problems.append(f"duplicate account code: {acct['code']}")
        else:
            seen_codes.add(acct["code"])
        if not acct.get("name"):
            problems.append(f"account {acct.get('code', i)} missing 'name'")
        for j, rule in enumerate(acct.get("rules", [])):
            if "pattern" in rule:
                try:
                    re.compile(rule["pattern"], re.IGNORECASE)
                except re.error as exc:
                    problems.append(f"account {acct.get('code')} rule {j} invalid regex: {exc}")
            elif not any(k in rule for k in ("contains", "reference_prefix", "min_amount", "max_amount")):
                problems.append(f"account {acct.get('code')} rule {j} has no match criteria")
    return problems


def _rule_matches(rule: dict[str, Any], txn: UnifiedRecord) -> tuple[bool, str]:
    """Evaluate a single rule against a unified record."""
    text = f"{txn.description_normalized} {txn.reference}".strip()
    reasons = []

    if "contains" in rule:
        needle = str(rule["contains"]).lower()
        if needle not in text.lower():
            return False, ""
        reasons.append(f"contains '{rule['contains']}'")

    if "pattern" in rule:
        if not re.search(rule["pattern"], text, re.IGNORECASE):
            return False, ""
        reasons.append(f"pattern '{rule['pattern']}'")

    if "reference_prefix" in rule:
        if not txn.reference.lower().startswith(str(rule["reference_prefix"]).lower()):
            return False, ""
        reasons.append(f"reference prefix '{rule['reference_prefix']}'")

    amount = txn.amount
    if "min_amount" in rule and amount < Decimal(str(rule["min_amount"])):
        return False, ""
    if "max_amount" in rule and amount > Decimal(str(rule["max_amount"])):
        return False, ""
    if "min_amount" in rule or "max_amount" in rule:
        reasons.append(f"amount in [{rule.get('min_amount', '-inf')}, {rule.get('max_amount', '+inf')}]")

    if "direction" in rule:
        direction = "credit" if txn.signed_amount >= 0 else "debit"
        if direction != rule["direction"]:
            return False, ""

    return True, "; ".join(reasons)


def categorize_records(
    records: list[UnifiedRecord],
    chart: dict[str, Any] | None,
) -> dict[str, Any]:
    """Categorize unified records against the chart of accounts.

    When no chart is supplied every record stays 'uncategorized'. Matching
    mutates only category fields — never amounts, dates or references.
    """
    uncategorized: list[dict[str, Any]] = []
    categorized = 0

    if chart:
        problems = validate_chart(chart)
        if problems:
            raise ValueError("invalid chart of accounts: " + "; ".join(problems))

    for txn in records:
        matched = False
        if chart:
            for acct in chart["accounts"]:
                for rule in acct.get("rules", []):
                    ok, basis = _rule_matches(rule, txn)
                    if ok:
                        txn.category = acct["code"]
                        txn.category_basis = f"account '{acct['name']}' matched by {basis}"
                        matched = True
                        categorized += 1
                        break
                if matched:
                    break
        if not matched:
            txn.category = "uncategorized"
            txn.category_basis = "no chart rule matched" if chart else "no chart of accounts supplied"
            uncategorized.append({
                "record_id": txn.record_id,
                "source_type": txn.source_type,
                "date": txn.transaction_date,
                "description": txn.description_normalized,
                "reference": txn.reference,
            })

    return {
        "total": len(records),
        "categorized": categorized,
        "uncategorized_count": len(uncategorized),
        "uncategorized": uncategorized,
    }
