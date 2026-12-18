"""Categorization tests — chart matching, priority, uncategorized handling."""

from __future__ import annotations

from pathlib import Path

import pytest

from recon_server.categorization import categorize_records, validate_chart
from recon_server.ingestion import ingest_group
from recon_server.standardization import standardize_group

from conftest import BANK_CSV, CHART


def _records(tmp_path: Path, content: str = BANK_CSV, kind: str = "bank"):
    ref = tmp_path / "f.csv"
    ref.write_text(content, encoding="utf-8")
    ingested = ingest_group([str(ref)], kind)
    return standardize_group(ingested)["records"]


def test_validate_chart_catches_problems():
    assert validate_chart({})  # no accounts
    assert validate_chart({"accounts": [{"code": "1"}]})  # missing name
    assert validate_chart({"accounts": [{"code": "1", "name": "x", "rules": [{"pattern": "["}]}]})  # bad regex
    assert not validate_chart(CHART)


def test_categorization_matching(tmp_path):
    records = _records(tmp_path)
    result = categorize_records(records, CHART)
    assert result["categorized"] > 0
    fee = next(r for r in records if r.reference == "FEE-01")
    assert fee.category == "6100"
    assert "Bank Fees" in fee.category_basis
    inv = next(r for r in records if r.reference == "INV-001")
    assert inv.category == "4000"


def test_first_matching_account_wins(tmp_path):
    chart = {
        "accounts": [
            {"code": "A", "name": "First", "rules": [{"contains": "fee"}]},
            {"code": "B", "name": "Second", "rules": [{"contains": "fee"}]},
        ]
    }
    records = _records(tmp_path)
    categorize_records(records, chart)
    fee = next(r for r in records if r.reference == "FEE-01")
    assert fee.category == "A"


def test_uncategorized_reported(tmp_path):
    records = _records(tmp_path)
    result = categorize_records(records, {"accounts": [{"code": "X", "name": "None", "rules": [{"contains": "zzz"}]}]})
    assert result["uncategorized_count"] == len(records)
    assert all("record_id" in u for u in result["uncategorized"])


def test_no_chart_leaves_uncategorized(tmp_path):
    records = _records(tmp_path)
    result = categorize_records(records, None)
    assert result["categorized"] == 0
    assert all(r.category == "uncategorized" for r in records)


def test_invalid_chart_raises(tmp_path):
    records = _records(tmp_path)
    with pytest.raises(ValueError, match="invalid chart"):
        categorize_records(records, {"accounts": []})
