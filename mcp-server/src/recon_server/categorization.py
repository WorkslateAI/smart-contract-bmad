"""Stage 3 — Transaction categorization using a configurable chart of accounts."""

from __future__ import annotations

import re
from typing import Any

from .storage import ArtifactStore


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


def load_chart(store: ArtifactStore, chart_id: str, version: int, chart: dict[str, Any]) -> dict[str, Any]:
    problems = validate_chart(chart)
    if problems:
        raise ValueError("invalid chart of accounts: " + "; ".join(problems))
    store.put_chart(chart_id, version, chart)
    return {"chart_id": chart_id, "version": version, "account_count": len(chart["accounts"])}


def _rule_matches(rule: dict[str, Any], txn: dict[str, Any]) -> tuple[bool, str]:
    """Evaluate a single rule against a transaction. Deterministic ordering of criteria."""
    haystacks = [txn.get("description", ""), txn.get("reference", "")]
    text = " ".join(h for h in haystacks if h)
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
        ref = (txn.get("reference") or "").lower()
        if not ref.startswith(str(rule["reference_prefix"]).lower()):
            return False, ""
        reasons.append(f"reference prefix '{rule['reference_prefix']}'")

    amount = float(txn.get("amount", 0))
    if "min_amount" in rule and amount < float(rule["min_amount"]):
        return False, ""
    if "max_amount" in rule and amount > float(rule["max_amount"]):
        return False, ""
    if "min_amount" in rule or "max_amount" in rule:
        reasons.append(
            f"amount in [{rule.get('min_amount', '-inf')}, {rule.get('max_amount', '+inf')}]"
        )

    if "direction" in rule and txn.get("direction") != rule["direction"]:
        return False, ""

    return True, "; ".join(reasons)


def categorize_dataset(
    store: ArtifactStore,
    dataset_id: str,
    chart_id: str,
    chart_version: int | None = None,
) -> dict[str, Any]:
    """Categorize standardized transactions against the chart of accounts.

    Deterministic conflict resolution: accounts are evaluated in chart order;
    the first account whose any rule matches wins. A rule with more criteria
    (higher specificity) within the same account does not reorder accounts.
    """
    dataset = store.get_dataset(dataset_id)
    artifact = dataset["artifacts"].get("standardized")
    if artifact is None:
        raise ValueError(f"dataset {dataset_id} has no standardized artifact")

    chart_entry = store.get_chart(chart_id, chart_version)
    chart = chart_entry["chart"]
    used_version = chart_entry["version"]

    transactions = artifact["transactions"]
    categorized = 0
    uncategorized: list[dict[str, Any]] = []

    for txn in transactions:
        matched = False
        for acct in chart["accounts"]:
            for rule in acct.get("rules", []):
                ok, basis = _rule_matches(rule, txn)
                if ok:
                    txn["category"] = acct["code"]
                    txn["category_basis"] = f"account '{acct['name']}' matched by {basis}"
                    matched = True
                    categorized += 1
                    break
            if matched:
                break
        if not matched:
            txn["category"] = "uncategorized"
            txn["category_basis"] = "no chart rule matched"
            uncategorized.append(
                {
                    "transaction_id": txn["transaction_id"],
                    "date": txn["date"],
                    "amount": txn["amount"],
                    "description": txn["description"],
                    "reference": txn["reference"],
                }
            )

    store.put_artifact(dataset_id, "categorized", artifact)
    store.audit.record(
        "categorization_completed",
        dataset_id=dataset_id,
        chart_id=chart_id,
        chart_version=used_version,
        categorized=categorized,
        uncategorized=len(uncategorized),
    )
    return {
        "dataset_id": dataset_id,
        "chart_id": chart_id,
        "chart_version": used_version,
        "total": len(transactions),
        "categorized": categorized,
        "uncategorized_count": len(uncategorized),
        "uncategorized": uncategorized,
    }
