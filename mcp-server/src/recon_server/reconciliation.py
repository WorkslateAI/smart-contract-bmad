"""Stage 3 — Deterministic cross-source reconciliation.

Matches across all three sources: invoices, bank statements and ledger.
Invoice-to-bank matching verifies invoice settlement against bank receipts;
bank-to-ledger matching pairs cash movements. Fully deterministic: identical
inputs and configuration always produce identical outputs. Matching operates
on signed_amount as normalized in Stage 1 — no re-normalization here.
"""

from __future__ import annotations

from collections.abc import Callable
from datetime import date
from decimal import Decimal
from typing import Any

from .models import UnifiedRecord, decimal_str


def _parse_date(s: str) -> date:
    return date.fromisoformat(s)


def _date_diff_days(a: str, b: str) -> int:
    return abs((_parse_date(a) - _parse_date(b)).days)


def _money_key(amount: Decimal, currency: str) -> str:
    return decimal_str(amount, currency)


def _same_money(a: UnifiedRecord, b: UnifiedRecord) -> bool:
    return a.currency == b.currency and _money_key(a.amount, a.currency) == _money_key(b.amount, b.currency)


def _match_pair(
    phase: str,
    a: UnifiedRecord,
    b: UnifiedRecord,
    a_label: str,
    b_label: str,
    day_gap: int,
) -> dict[str, Any]:
    basis_base = {
        "exact_reference": "exact match on amount and reference",
        "amount_date": "exact match on amount and date",
        "tolerance": "match within configured amount/date tolerance",
    }[phase]
    basis = basis_base
    if day_gap > 0:
        basis += f"; dates differ by {day_gap} day(s) — timing difference"
    return {
        f"{a_label}_record_id": a.record_id,
        f"{b_label}_record_id": b.record_id,
        "sources": sorted({a.source_type, b.source_type}),
        "amount": decimal_str(a.amount, a.currency),
        "currency": a.currency,
        f"{a_label}_date": a.transaction_date,
        f"{b_label}_date": b.transaction_date,
        "reference": a.reference,
        "description": a.description_normalized,
        "match_phase": phase,
        "match_basis": basis,
        "timing_difference": day_gap > 0,
        "date_gap_days": day_gap,
    }


def _pair_match(
    pool_a: list[UnifiedRecord],
    pool_b: list[UnifiedRecord],
    a_label: str,
    b_label: str,
    date_tolerance_days: int,
    amount_tolerance: Decimal,
) -> tuple[list[dict[str, Any]], set[str], set[str]]:
    """Match two pools in strict deterministic phases. Returns (matches,
    used ids in pool a, used ids in pool b)."""
    matched: list[dict[str, Any]] = []
    used_a: set[str] = set()
    used_b: set[str] = set()

    def try_match(phase: str, predicate: Callable[[UnifiedRecord, UnifiedRecord], bool]) -> None:
        for a in pool_a:
            if a.record_id in used_a:
                continue
            best = None
            for b in pool_b:
                if b.record_id in used_b:
                    continue
                if predicate(a, b) and (
                    best is None
                    or b.transaction_date < best.transaction_date
                    or (b.transaction_date == best.transaction_date and b.record_id < best.record_id)
                ):
                    best = b
            if best is not None:
                used_a.add(a.record_id)
                used_b.add(best.record_id)
                day_gap = _date_diff_days(a.transaction_date, best.transaction_date)
                matched.append(_match_pair(phase, a, best, a_label, b_label, day_gap))

    # Phase 1: exact amount + matching non-empty reference
    try_match(
        "exact_reference",
        lambda a, b: bool(a.reference)
        and bool(b.reference)
        and a.reference.strip().lower() == b.reference.strip().lower()
        and _same_money(a, b),
    )

    # Phase 2: exact amount + exact date
    try_match(
        "amount_date",
        lambda a, b: _same_money(a, b) and a.transaction_date == b.transaction_date,
    )

    # Phase 3: tolerance — amount within tolerance, date within window
    def within_tolerance(a: UnifiedRecord, b: UnifiedRecord) -> bool:
        if a.currency != b.currency:
            return False
        floor = Decimal("0.005")
        return (
            abs(a.amount - b.amount) <= max(amount_tolerance, floor)
            and _date_diff_days(a.transaction_date, b.transaction_date) <= date_tolerance_days
        )

    try_match("tolerance", within_tolerance)
    return matched, used_a, used_b


def _unmatched_item(rec: UnifiedRecord) -> dict[str, Any]:
    return {
        "record_id": rec.record_id,
        "source_file_id": rec.source_file_id,
        "date": rec.transaction_date,
        "amount": decimal_str(rec.amount, rec.currency),
        "currency": rec.currency,
        "signed_amount": decimal_str(rec.signed_amount, rec.currency),
        "reference": rec.reference,
        "description": rec.description_normalized,
    }


def reconcile(
    invoices: list[UnifiedRecord],
    bank: list[UnifiedRecord],
    ledger: list[UnifiedRecord],
    date_tolerance_days: int = 3,
    amount_tolerance: Decimal = Decimal("0"),
) -> dict[str, Any]:
    """Cross-source reconciliation across invoices, bank and ledger.

    Two pairing passes run in deterministic order:
      1. invoice-to-bank — verifies invoice settlement against bank cash movements
      2. bank-to-ledger — pairs bank cash movements with ledger entries
    A bank record consumed by an invoice match remains available for the
    bank-to-ledger pass: settlement and posting are independent facts.
    """
    for pool in (invoices, bank, ledger):
        pool.sort(key=lambda r: (r.transaction_date, r.record_id))

    # Pass 1: invoice → bank (settlement)
    ib_matched, used_invoices, used_bank_by_invoice = _pair_match(
        invoices, bank, "invoice", "bank", date_tolerance_days, amount_tolerance
    )

    # Pass 2: bank → ledger (posting) — full bank pool participates
    bl_matched, used_bank, used_ledger = _pair_match(
        bank, ledger, "bank", "ledger", date_tolerance_days, amount_tolerance
    )

    # duplicates reported from Stage 1 flagging (shared duplicate-group ids)
    duplicates: list[dict[str, Any]] = []
    for pool in (invoices, bank, ledger):
        for rec in pool:
            if rec.duplicate_group_id:
                duplicates.append({
                    "source": rec.source_type,
                    "record_id": rec.record_id,
                    "duplicate_group_id": rec.duplicate_group_id,
                    "amount": decimal_str(rec.amount, rec.currency),
                    "currency": rec.currency,
                    "date": rec.transaction_date,
                    "reference": rec.reference,
                    "description": rec.description_normalized,
                })

    unmatched_invoices = [_unmatched_item(r) for r in invoices if r.record_id not in used_invoices]
    unmatched_bank = [_unmatched_item(r) for r in bank if r.record_id not in used_bank]
    unmatched_ledger = [_unmatched_item(r) for r in ledger if r.record_id not in used_ledger]

    # outstanding classification from signed amounts (positive = money in)
    outstanding_deposits = [
        {**item, "classification": "outstanding_deposit"}
        for item, rec in zip(
            unmatched_bank,
            [r for r in bank if r.record_id not in used_bank],
            strict=True,
        )
        if rec.signed_amount > 0
    ]
    outstanding_checks = [
        {**item, "classification": "outstanding_check"}
        for item, rec in zip(
            unmatched_ledger,
            [r for r in ledger if r.record_id not in used_ledger],
            strict=True,
        )
        if rec.signed_amount < 0
    ]

    matched = ib_matched + bl_matched
    timing_differences = [m for m in matched if m["timing_difference"]]

    dep_total = sum(Decimal(d["amount"]) for d in outstanding_deposits)
    chk_total = sum(Decimal(c["amount"]) for c in outstanding_checks)

    return {
        "parameters": {
            "date_tolerance_days": date_tolerance_days,
            "amount_tolerance": str(amount_tolerance),
        },
        "summary": {
            "invoice_count": len(invoices),
            "bank_transaction_count": len(bank),
            "ledger_transaction_count": len(ledger),
            "matched_count": len(matched),
            "invoice_bank_matched_count": len(ib_matched),
            "bank_ledger_matched_count": len(bl_matched),
            "unmatched_invoice_count": len(unmatched_invoices),
            "unmatched_bank_count": len(unmatched_bank),
            "unmatched_ledger_count": len(unmatched_ledger),
            "duplicate_count": len(duplicates),
            "timing_difference_count": len(timing_differences),
            "outstanding_deposits_total": decimal_str(dep_total) if dep_total else "0.00",
            "outstanding_checks_total": decimal_str(chk_total) if chk_total else "0.00",
        },
        "matched": matched,
        "invoice_bank_matches": ib_matched,
        "bank_ledger_matches": bl_matched,
        "unmatched_invoices": unmatched_invoices,
        "unmatched_bank": unmatched_bank,
        "unmatched_ledger": unmatched_ledger,
        "duplicates": duplicates,
        "outstanding_deposits": outstanding_deposits,
        "outstanding_checks": outstanding_checks,
        "timing_differences": timing_differences,
    }
