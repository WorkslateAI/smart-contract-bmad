"""Stage 4 — Deterministic bank-to-ledger reconciliation matching engine.

Fully deterministic: identical inputs always produce identical outputs.
Matching proceeds in strict phases (exact reference, amount+date, tolerance)
so results never depend on iteration ordering side effects.
"""

from __future__ import annotations

from collections.abc import Callable
from datetime import date
from typing import Any

from .storage import ArtifactStore


def _parse_date(s: str) -> date:
    return date.fromisoformat(s)


def _date_diff_days(a: str, b: str) -> int:
    return abs((_parse_date(a) - _parse_date(b)).days)


def _amount_key(amount: float) -> str:
    return f"{amount:.2f}"


def reconcile(
    store: ArtifactStore,
    bank_dataset: str,
    ledger_dataset: str,
    date_tolerance_days: int = 3,
    amount_tolerance: float = 0.0,
) -> dict[str, Any]:
    """Run deterministic reconciliation between two standardized+categorized datasets.

    Direction semantics: bank credits (money in) correspond to ledger debits on the
    cash account and vice versa, so matching compares amounts regardless of direction
    but classifies unmatched items by direction for outstanding deposit/check analysis.
    """
    bank_art = store.get_dataset(bank_dataset)["artifacts"].get("categorized") or store.get_dataset(
        bank_dataset
    )["artifacts"].get("standardized")
    ledger_art = store.get_dataset(ledger_dataset)["artifacts"].get("categorized") or store.get_dataset(
        ledger_dataset
    )["artifacts"].get("standardized")
    if bank_art is None:
        raise ValueError(f"bank dataset {bank_dataset} is not standardized")
    if ledger_art is None:
        raise ValueError(f"ledger dataset {ledger_dataset} is not standardized")

    bank_txns = [dict(t) for t in bank_art["transactions"]]
    ledger_txns = [dict(t) for t in ledger_art["transactions"]]

    # Sort for determinism.
    bank_txns.sort(key=lambda t: (t["date"], t["transaction_id"]))
    ledger_txns.sort(key=lambda t: (t["date"], t["transaction_id"]))

    # --- duplicate detection (within each source) -----------------------
    duplicates: list[dict[str, Any]] = []
    dup_ids: set[str] = set()

    def detect_duplicates(txns: list[dict[str, Any]], source: str) -> None:
        seen: dict[tuple[str, str, str], dict[str, Any]] = {}
        for t in txns:
            key = (_amount_key(t["amount"]), t["date"], (t.get("reference") or "").lower())
            if key in seen:
                duplicates.append(
                    {
                        "source": source,
                        "transaction_id": t["transaction_id"],
                        "duplicate_of": seen[key]["transaction_id"],
                        "amount": t["amount"],
                        "date": t["date"],
                        "reference": t.get("reference", ""),
                        "description": t.get("description", ""),
                    }
                )
                dup_ids.add(t["transaction_id"])
            else:
                seen[key] = t

    detect_duplicates(bank_txns, "bank")
    detect_duplicates(ledger_txns, "ledger")

    eligible_bank = [t for t in bank_txns if t["transaction_id"] not in dup_ids]
    eligible_ledger = [t for t in ledger_txns if t["transaction_id"] not in dup_ids]

    matched: list[dict[str, Any]] = []
    used_bank: set[str] = set()
    used_ledger: set[str] = set()

    def try_match(phase: str, predicate: Callable[[dict[str, Any], dict[str, Any]], Any]) -> None:
        for b in eligible_bank:
            if b["transaction_id"] in used_bank:
                continue
            best = None
            for led in eligible_ledger:
                if led["transaction_id"] in used_ledger:
                    continue
                if predicate(b, led) and (
                    best is None
                    or led["date"] < best["date"]
                    or (led["date"] == best["date"] and led["transaction_id"] < best["transaction_id"])
                ):
                    best = led
            if best is not None:
                used_bank.add(b["transaction_id"])
                used_ledger.add(best["transaction_id"])
                day_gap = _date_diff_days(b["date"], best["date"])
                matched.append(
                    {
                        "bank_transaction_id": b["transaction_id"],
                        "ledger_transaction_id": best["transaction_id"],
                        "amount": b["amount"],
                        "bank_date": b["date"],
                        "ledger_date": best["date"],
                        "reference": b.get("reference", ""),
                        "description": b.get("description", ""),
                        "match_phase": phase,
                        "match_basis": _basis(phase, day_gap),
                        "timing_difference": day_gap > 0,
                        "date_gap_days": day_gap,
                    }
                )

    def _basis(phase: str, day_gap: int) -> str:
        base = {
            "exact_reference": "exact match on amount and reference",
            "amount_date": "exact match on amount and date",
            "tolerance": "match within configured amount/date tolerance",
        }[phase]
        if day_gap > 0:
            base += f"; dates differ by {day_gap} day(s) — timing difference"
        return base

    # Phase 1: exact amount + matching non-empty reference
    try_match(
        "exact_reference",
        lambda b, led: b.get("reference")
        and led.get("reference")
        and b["reference"].strip().lower() == led["reference"].strip().lower()
        and _amount_key(b["amount"]) == _amount_key(led["amount"]),
    )

    # Phase 2: exact amount + exact date
    try_match(
        "amount_date",
        lambda b, led: _amount_key(b["amount"]) == _amount_key(led["amount"]) and b["date"] == led["date"],
    )

    # Phase 3: tolerance matching — amount within tolerance, date within window
    tol = float(amount_tolerance)
    try_match(
        "tolerance",
        lambda b, led: abs(b["amount"] - led["amount"]) <= max(tol, 0.005)
        and _date_diff_days(b["date"], led["date"]) <= date_tolerance_days,
    )

    # --- classify unmatched items ---------------------------------------
    unmatched_bank: list[dict[str, Any]] = []
    unmatched_ledger: list[dict[str, Any]] = []
    outstanding_deposits: list[dict[str, Any]] = []
    outstanding_checks: list[dict[str, Any]] = []

    for b in eligible_bank:
        if b["transaction_id"] in used_bank:
            continue
        item = {
            "transaction_id": b["transaction_id"],
            "date": b["date"],
            "amount": b["amount"],
            "direction": b["direction"],
            "reference": b.get("reference", ""),
            "description": b.get("description", ""),
        }
        unmatched_bank.append(item)
        # bank credit not yet in ledger → deposit in transit/outstanding deposit
        if b["direction"] == "credit":
            outstanding_deposits.append({**item, "classification": "outstanding_deposit"})

    for led in eligible_ledger:
        if led["transaction_id"] in used_ledger:
            continue
        item = {
            "transaction_id": led["transaction_id"],
            "date": led["date"],
            "amount": led["amount"],
            "direction": led["direction"],
            "reference": led.get("reference", ""),
            "description": led.get("description", ""),
        }
        unmatched_ledger.append(item)
        # ledger debit (payment recorded) not yet cleared the bank → outstanding check
        if led["direction"] == "debit":
            outstanding_checks.append({**item, "classification": "outstanding_check"})

    timing_differences = [m for m in matched if m["timing_difference"]]

    bank_total = sum(t["amount"] for t in eligible_bank)
    ledger_total = sum(t["amount"] for t in eligible_ledger)

    result = {
        "parameters": {"date_tolerance_days": date_tolerance_days, "amount_tolerance": amount_tolerance},
        "summary": {
            "bank_transaction_count": len(bank_txns),
            "ledger_transaction_count": len(ledger_txns),
            "matched_count": len(matched),
            "unmatched_bank_count": len(unmatched_bank),
            "unmatched_ledger_count": len(unmatched_ledger),
            "duplicate_count": len(duplicates),
            "timing_difference_count": len(timing_differences),
            "outstanding_deposits_total": round(sum(d["amount"] for d in outstanding_deposits), 2),
            "outstanding_checks_total": round(sum(c["amount"] for c in outstanding_checks), 2),
            "bank_total": round(bank_total, 2),
            "ledger_total": round(ledger_total, 2),
        },
        "matched": matched,
        "unmatched_bank": unmatched_bank,
        "unmatched_ledger": unmatched_ledger,
        "duplicates": duplicates,
        "outstanding_deposits": outstanding_deposits,
        "outstanding_checks": outstanding_checks,
        "timing_differences": timing_differences,
    }

    run_id = store.create_run(bank_dataset, ledger_dataset)
    result["run_id"] = run_id
    store.put_run_result(run_id, result)
    return result
