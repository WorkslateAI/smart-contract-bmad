"""Standardization tests — unified schema, sign conventions, duplicates,
validation, determinism."""

from __future__ import annotations

from decimal import Decimal
from pathlib import Path

import pytest

from recon_server.ingestion import ingest_group
from recon_server.standardization import normalize_date, parse_amount, standardize_group

from conftest import BANK_CSV, LEDGER_CSV


def _write(tmp_path: Path, name: str, content: str) -> str:
    tmp_path.mkdir(parents=True, exist_ok=True)
    path = tmp_path / name
    path.write_text(content, encoding="utf-8")
    return str(path)


def _std(tmp_path, content, kind, name="f.csv", **kwargs):
    ref = _write(tmp_path, name, content)
    ingested = ingest_group([ref], kind)
    return standardize_group(ingested, **kwargs)


def test_date_normalization_formats():
    assert normalize_date("2024-01-05") == "2024-01-05"
    assert normalize_date("01/05/2024") in ("2024-01-05", "2024-05-01")
    assert normalize_date("2024-01-05T10:30:00") == "2024-01-05"
    with pytest.raises(ValueError):
        normalize_date("not-a-date")


def test_amount_parsing_decimal_precision():
    assert parse_amount("1,234.56") == Decimal("1234.56")
    assert parse_amount("(100.00)") == Decimal("-100.00")
    assert parse_amount("$50.25") == Decimal("50.25")
    assert parse_amount(-7.5) == Decimal("-7.5")
    with pytest.raises(ValueError):
        parse_amount("abc")


def test_unified_schema_fields(tmp_path):
    result = _std(tmp_path, BANK_CSV, "bank")
    rec = result["records"][0].to_dict()
    for field in (
        "record_id", "source_type", "source_file_id", "source_location", "transaction_date",
        "currency", "amount", "debit", "credit", "signed_amount", "reference",
        "description_raw", "description_normalized", "extraction", "validation",
    ):
        assert field in rec, f"missing unified field: {field}"
    # decimal strings, never floats
    assert isinstance(rec["amount"], str)
    assert "." in rec["amount"]


def test_sign_conventions_bank_vs_ledger(tmp_path):
    bank = _std(tmp_path / "b", BANK_CSV, "bank")
    ledger = _std(tmp_path / "l", LEDGER_CSV, "ledger")

    # bank: credit positive money-in — deposit rows positive, fee row negative
    fee = next(r for r in bank["records"] if r.reference == "FEE-01")
    assert fee.signed_amount < 0
    dep = next(r for r in bank["records"] if r.reference == "INV-001")
    assert dep.signed_amount > 0

    # ledger: debit positive money-in — receipt rows positive, check row negative
    chk = next(r for r in ledger["records"] if r.reference == "CHK-1003")
    assert chk.signed_amount < 0
    inv = next(r for r in ledger["records"] if r.reference == "INV-001")
    assert inv.signed_amount > 0

    # source's own debit/credit preserved as stated
    assert chk.credit == Decimal("950.00")
    assert chk.debit is None


def test_deterministic_rerun_identical(tmp_path):
    first = _std(tmp_path, BANK_CSV, "bank")
    second = _std(tmp_path, BANK_CSV, "bank")
    assert [r.to_dict() for r in first["records"]] == [r.to_dict() for r in second["records"]]


def test_duplicates_flagged_and_kept(tmp_path):
    result = _std(tmp_path, BANK_CSV, "bank")
    dup_records = [r for r in result["records"] if r.duplicate_group_id]
    # both copies of DEP-002 are kept and share one group id
    assert len(dup_records) == 2
    assert dup_records[0].duplicate_group_id == dup_records[1].duplicate_group_id
    assert all(r.validation["status"] == "flagged" for r in dup_records)


def test_rejected_records_reported_with_reason_and_location(tmp_path):
    content = "Date,Description,Reference,Amount\n2024-01-05,Good,G-1,100.00\nbad-date,Bad,B-1,50.00\n"
    result = _std(tmp_path, content, "bank")
    assert result["record_count"] == 1
    assert result["rejected_count"] == 1
    rejected = result["rejected"][0].to_dict()
    assert "date" in rejected["reason"].lower() or "unrecognized" in rejected["reason"].lower()
    assert rejected["source_location"]["row"] == 3
    assert rejected["source_file_id"]


def test_description_normalization_preserves_raw(tmp_path):
    content = 'Date,Description,Amount\n2024-01-05,"  multiple   spaces  ",100.00\n'
    result = _std(tmp_path, content, "bank")
    rec = result["records"][0]
    assert rec.description_normalized == "multiple spaces"
    assert "  multiple   spaces  " in rec.description_raw


def test_currency_mismatch_flagged(tmp_path):
    content = "Date,Description,Amount,Currency\n2024-01-05,Item,100.00,EUR\n"
    result = _std(tmp_path, content, "bank", declared_currency="USD")
    rec = result["records"][0]
    assert rec.currency == "EUR"
    assert rec.validation["status"] == "flagged"
    assert any(i["type"] == "currency_mismatch" for i in rec.validation["issues"])


def test_pdf_rows_low_confidence_flagged(pdf_file):
    ingested = ingest_group([pdf_file], "bank")
    result = standardize_group(ingested)
    assert result["record_count"] == 3
    for rec in result["records"]:
        assert rec.extraction["method"] == "pdf"
        assert any(i["type"] == "low_extraction_confidence" for i in rec.validation["issues"])


def test_invoice_signed_amount_positive_money_in(tmp_path):
    content = "Invoice Number,Invoice Date,Total Amount\nINV-100,2024-01-05,750.00\n"
    result = _std(tmp_path, content, "invoice")
    rec = result["records"][0]
    assert rec.signed_amount == Decimal("750.00")
    assert rec.source_type == "invoice"
