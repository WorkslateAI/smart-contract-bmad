"""Story 10.3 — standardization tests."""

import pytest

from recon_server.ingestion import ingest_file
from recon_server.standardization import detect_mapping, normalize_date, standardize_dataset
from recon_server.storage import ArtifactStore


def _ingest(store, b64, kind="bank"):
    return ingest_file(store, "f.csv", b64, kind)["dataset_id"]


def test_date_normalization_formats():
    assert normalize_date("01/05/2024") in ("2024-01-05", "2024-05-01")
    assert normalize_date("2024-01-05") == "2024-01-05"
    assert normalize_date("2024-01-05T10:30:00") == "2024-01-05"
    assert normalize_date("15 Jan 2024") == "2024-01-15"
    with pytest.raises(ValueError):
        normalize_date("not-a-date")


def test_auto_column_detection():
    mapping = detect_mapping(["Date", "Description", "Reference", "Amount"])
    assert mapping["date"] == "Date"
    assert mapping["amount"] == "Amount"
    assert mapping["reference"] == "Reference"


def test_signed_amount_split_into_direction(bank_csv_b64):
    store = ArtifactStore()
    ds = _ingest(store, bank_csv_b64)
    result = standardize_dataset(store, ds, "bank")
    assert result["quarantined_count"] == 0
    artifact = store.get_dataset(ds)["artifacts"]["standardized"]
    txns = artifact["transactions"]
    fee = next(t for t in txns if t["reference"] == "FEE-01")
    assert fee["direction"] == "debit"
    assert fee["amount"] == 25.0
    dep = next(t for t in txns if t["reference"] == "DEP-001")
    assert dep["direction"] == "credit"


def test_debit_credit_columns(ledger_csv_b64):
    store = ArtifactStore()
    ds = _ingest(store, ledger_csv_b64, "ledger")
    result = standardize_dataset(store, ds, "ledger")
    assert result["transaction_count"] == 5
    assert result["quarantined_count"] == 0
    artifact = store.get_dataset(ds)["artifacts"]["standardized"]
    payment = next(t for t in artifact["transactions"] if t["reference"] == "CHK-1001")
    assert payment["direction"] == "debit"
    # US date format normalized
    assert payment["date"] == "2024-01-05"


def test_quarantine_of_bad_rows():
    import base64

    content = b"Date,Description,Amount\n2024-01-01,Good,100\nbad-date,Bad,50\n"
    store = ArtifactStore()
    ds = _ingest(store, base64.b64encode(content).decode())
    result = standardize_dataset(store, ds, "bank")
    assert result["transaction_count"] == 1
    assert result["quarantined_count"] == 1
    assert result["quarantined"][0]["reason"]
