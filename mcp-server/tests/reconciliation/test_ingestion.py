"""Ingestion tests — file references, XLSX/CSV/PDF, source locations,
extraction confidence, source preservation."""

from __future__ import annotations

import base64
import hashlib
from pathlib import Path

import openpyxl
import pytest

from conftest import BANK_CSV, PDF_LINES
from recon_server.ingestion import IngestionError, ingest_file, ingest_group, parse_csv


def _write(tmp_path: Path, name: str, content: str) -> str:
    path = tmp_path / name
    path.write_text(content, encoding="utf-8")
    return str(path)


def test_csv_ingestion_success(tmp_path):
    ref = _write(tmp_path, "bank.csv", BANK_CSV)
    result = ingest_file(ref, "bank")
    assert result["row_count"] == 6
    assert result["format"] == "csv"
    assert result["extraction"]["method"] == "csv"
    assert result["extraction"]["confidence"] == 1.0
    # rows carry source locations
    assert all("row" in r["location"] for r in result["rows"])


def test_xlsx_ingestion(tmp_path):
    path = tmp_path / "invoices.xlsx"
    wb = openpyxl.Workbook()
    ws = wb.active
    ws.append(["Invoice Number", "Invoice Date", "Total Amount"])
    ws.append(["INV-001", "2024-01-05", 1200.00])
    ws.append(["INV-002", "2024-01-07", 3400.00])
    wb.save(path)
    result = ingest_file(str(path), "invoice")
    assert result["row_count"] == 2
    assert result["format"] == "xlsx"
    assert result["rows"][0]["location"]["row"] == 2
    assert "sheet" in result["rows"][0]["location"]


def test_pdf_ingestion_text_based(pdf_file):
    result = ingest_file(pdf_file, "bank")
    assert result["format"] == "pdf"
    assert result["row_count"] == len(PDF_LINES)
    # pdf extraction carries reduced confidence — never silently accepted
    assert result["extraction"]["confidence"] < 1.0
    assert all("page" in r["location"] and "line" in r["location"] for r in result["rows"])


def test_pdf_scanned_rejected(scanned_pdf_file):
    with pytest.raises(IngestionError, match="no extractable text"):
        ingest_file(scanned_pdf_file, "bank")


def test_unsupported_file_type(tmp_path):
    ref = _write(tmp_path, "data.exe", "binary")
    with pytest.raises(IngestionError, match="unsupported file type"):
        ingest_file(ref, "bank")


def test_file_not_found():
    with pytest.raises(IngestionError, match="file not found"):
        ingest_file("does/not/exist.csv", "bank")


def test_original_file_unmodified(tmp_path):
    ref = _write(tmp_path, "bank.csv", BANK_CSV)
    before = hashlib.sha256(Path(ref).read_bytes()).hexdigest()
    ingest_file(ref, "bank")
    after = hashlib.sha256(Path(ref).read_bytes()).hexdigest()
    assert before == after


def test_file_uri_reference(tmp_path):
    ref = _write(tmp_path, "bank.csv", BANK_CSV)
    uri = Path(ref).as_uri()
    result = ingest_file(uri, "bank")
    assert result["row_count"] == 6


def test_data_uri_base64_csv_ingestion():
    encoded = base64.b64encode(BANK_CSV.encode("utf-8")).decode("ascii")
    result = ingest_file(f"data:text/csv;name=bank.csv;base64,{encoded}", "bank")
    assert result["row_count"] == 6
    assert result["format"] == "csv"
    assert result["filename"] == "bank.csv"
    assert result["reference"] == "inline:bank.csv"


def test_bare_base64_csv_ingestion():
    encoded = base64.b64encode(BANK_CSV.encode("utf-8")).decode("ascii")
    result = ingest_file(encoded, "bank")
    assert result["row_count"] == 6
    assert result["format"] == "csv"
    assert result["filename"] == "inline-content.csv"


def test_ingest_group_reports_file_errors(tmp_path):
    good = _write(tmp_path, "bank.csv", BANK_CSV)
    bad = _write(tmp_path, "broken.exe", "x")
    result = ingest_group([good, bad], "bank")
    assert result["file_count"] == 1
    assert len(result["file_errors"]) == 1
    assert result["file_errors"][0]["reference"] == bad


def test_csv_encoding_and_delimiter_variations(tmp_path):
    content = "Date;Description;Amount\n2024-01-05;Item;100.00\n2024-01-06;Other;200.00\n"
    ref = _write(tmp_path, "semi.csv", content)
    rows = parse_csv(Path(ref).read_bytes())
    assert len(rows) == 2
    assert rows[0]["columns"]["Description"] == "Item"
