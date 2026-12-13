"""Story 10.2 — ingestion tests."""

import base64

import pytest

from recon_server.ingestion import IngestionError, ingest_file, parse_csv
from recon_server.storage import ArtifactStore


def test_csv_ingestion_success(bank_csv_b64):
    store = ArtifactStore()
    result = ingest_file(store, "bank.csv", bank_csv_b64, "bank")
    assert result["row_count"] == 7
    assert result["format"] == "csv"
    assert result["dataset_id"].startswith("ds-")
    assert "Date" in result["columns"]
    # metadata captured for audit
    ds = store.get_dataset(result["dataset_id"])
    assert ds["metadata"]["filename"] == "bank.csv"
    assert ds["metadata"]["row_count"] == 7


def test_semicolon_delimited_csv():
    content = b"Date;Description;Amount\n2024-01-01;Test;100.00\n"
    rows = parse_csv(content)
    assert rows[0]["Description"] == "Test"


def test_latin1_encoding_csv():
    content = "Date,Description,Amount\n2024-01-01,Café payment,10.00\n".encode("cp1252")
    rows = parse_csv(content)
    assert len(rows) == 1


def test_malformed_file_rejected():
    store = ArtifactStore()
    with pytest.raises(IngestionError):
        ingest_file(store, "bank.csv", base64.b64encode(b"").decode(), "bank")


def test_invalid_base64_rejected():
    store = ArtifactStore()
    with pytest.raises(IngestionError, match="base64"):
        ingest_file(store, "bank.csv", "!!!not-base64!!!", "bank")


def test_unsupported_type_rejected():
    store = ArtifactStore()
    with pytest.raises(IngestionError, match="unsupported file type"):
        ingest_file(store, "bank.pdf", base64.b64encode(b"x").decode(), "bank")


def test_legacy_xls_rejected():
    store = ArtifactStore()
    with pytest.raises(IngestionError, match="legacy"):
        ingest_file(store, "bank.xls", base64.b64encode(b"x").decode(), "bank")


def test_oversized_file_rejected():
    store = ArtifactStore()
    big = base64.b64encode(b"x" * (21 * 1024 * 1024)).decode()
    with pytest.raises(IngestionError, match="maximum size"):
        ingest_file(store, "bank.csv", big, "bank")


def test_excel_ingestion(tmp_path):
    import io

    import openpyxl

    wb = openpyxl.Workbook()
    ws = wb.active
    ws.append(["Date", "Description", "Amount"])
    ws.append(["2024-01-01", "Test deposit", 100.0])
    buf = io.BytesIO()
    wb.save(buf)
    store = ArtifactStore()
    result = ingest_file(store, "bank.xlsx", base64.b64encode(buf.getvalue()).decode(), "bank")
    assert result["row_count"] == 1
    assert result["format"] == "excel"
