"""Three-way reconciliation tests — invoices/bank/ledger matching,
duplicates, outstanding classification, determinism."""

from __future__ import annotations

from decimal import Decimal
from pathlib import Path

from recon_server.ingestion import ingest_group
from recon_server.reconciliation import reconcile
from recon_server.standardization import standardize_group

from conftest import BANK_CSV, INVOICES_CSV, LEDGER_CSV


def _pools(tmp_path: Path):
    refs = {}
    for name, content, kind in (
        ("inv.csv", INVOICES_CSV, "invoice"),
        ("bank.csv", BANK_CSV, "bank"),
        ("led.csv", LEDGER_CSV, "ledger"),
    ):
        path = tmp_path / name
        path.write_text(content, encoding="utf-8")
        refs[kind] = str(path)
    pools = {}
    for kind, ref in refs.items():
        ingested = ingest_group([ref], kind)
        pools[kind] = standardize_group(ingested)["records"]
    return pools


def test_three_way_matching(tmp_path):
    pools = _pools(tmp_path)
    result = reconcile(pools["invoice"], pools["bank"], pools["ledger"])

    # invoice↔bank: INV-001/002/003 settle, INV-004 does not
    assert result["summary"]["invoice_bank_matched_count"] == 3
    assert result["summary"]["unmatched_invoice_count"] == 1
    unmatched_inv = result["unmatched_invoices"][0]
    assert unmatched_inv["reference"] == "INV-004"

    # bank↔ledger: three invoice receipts + one deposit match
    assert result["summary"]["bank_ledger_matched_count"] == 4
    assert result["summary"]["unmatched_bank_count"] >= 1  # FEE-01 unmatched
    assert result["summary"]["unmatched_ledger_count"] == 1  # CHK-1003 unmatched
    assert result["unmatched_ledger"][0]["reference"] == "CHK-1003"


def test_match_basis_recorded(tmp_path):
    pools = _pools(tmp_path)
    result = reconcile(pools["invoice"], pools["bank"], pools["ledger"])
    for match in result["matched"]:
        assert match["match_basis"]
        assert match["match_phase"] in ("exact_reference", "amount_date", "tolerance")
        assert len(match["sources"]) == 2


def test_duplicates_detected(tmp_path):
    pools = _pools(tmp_path)
    result = reconcile(pools["invoice"], pools["bank"], pools["ledger"])
    dup_refs = {d["reference"] for d in result["duplicates"]}
    assert "DEP-002" in dup_refs
    assert all(d["duplicate_group_id"] for d in result["duplicates"])


def test_outstanding_deposits_and_checks(tmp_path):
    pools = _pools(tmp_path)
    result = reconcile(pools["invoice"], pools["bank"], pools["ledger"])
    # ledger credit CHK-1003 (money out) never cleared → outstanding check
    check_refs = {c["reference"] for c in result["outstanding_checks"]}
    assert "CHK-1003" in check_refs
    assert Decimal(result["summary"]["outstanding_checks_total"]) == Decimal("950.00")


def test_determinism_identical_inputs(tmp_path):
    pools = _pools(tmp_path)
    first = reconcile(
        [r for r in pools["invoice"]], [r for r in pools["bank"]], [r for r in pools["ledger"]]
    )
    pools2 = _pools(tmp_path)
    second = reconcile(pools2["invoice"], pools2["bank"], pools2["ledger"])
    assert first == second


def test_tolerance_matching(tmp_path):
    inv_csv = "Invoice Number,Invoice Date,Total Amount\nINV-T,2024-01-05,100.00\n"
    bank_csv = "Date,Description,Reference,Amount\n2024-01-08,Late payment,OTHER-REF,100.00\n"
    led_csv = "Posted Date,Memo,Ref,Debit,Credit\n01/08/2024,Late receipt,OTHER-LED,100.00,\n"
    for name, content in (("i.csv", inv_csv), ("b.csv", bank_csv), ("l.csv", led_csv)):
        (tmp_path / name).write_text(content, encoding="utf-8")
    pools = {}
    for name, kind in (("i.csv", "invoice"), ("b.csv", "bank"), ("l.csv", "ledger")):
        pools[kind] = standardize_group(ingest_group([str(tmp_path / name)], kind))["records"]
    # references differ — only tolerance window (3 days) can match
    result = reconcile(pools["invoice"], pools["bank"], pools["ledger"], date_tolerance_days=3)
    assert result["summary"]["invoice_bank_matched_count"] == 1
    match = result["invoice_bank_matches"][0]
    assert match["match_phase"] == "tolerance"
    assert match["timing_difference"] is True
    assert match["date_gap_days"] == 3


def test_no_currency_conversion_mixed_currencies_not_matched(tmp_path):
    inv_csv = "Invoice Number,Invoice Date,Total Amount,Currency\nINV-C,2024-01-05,100.00,EUR\n"
    bank_csv = "Date,Description,Reference,Amount\n2024-01-05,Payment INV-C,INV-C,100.00\n"
    for name, content in (("i.csv", inv_csv), ("b.csv", bank_csv)):
        (tmp_path / name).write_text(content, encoding="utf-8")
    pools = {}
    for name, kind in (("i.csv", "invoice"), ("b.csv", "bank")):
        pools[kind] = standardize_group(ingest_group([str(tmp_path / name)], kind))["records"]
    result = reconcile(pools["invoice"], pools["bank"], pools["ledger"] if "ledger" in pools else [])
    # EUR invoice vs USD bank record — different currencies never match
    assert result["summary"]["invoice_bank_matched_count"] == 0
