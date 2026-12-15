"""Stage 1 — Raw financial file ingestion (Excel/CSV)."""

from __future__ import annotations

import csv
import io
from typing import Any

import openpyxl

from .storage import MAX_UPLOAD_BYTES, ArtifactStore


class IngestionError(Exception):
    """Structured ingestion failure."""


def parse_csv(content: bytes) -> list[dict[str, Any]]:
    """Parse CSV bytes into raw row dicts, handling encoding and delimiter variation."""
    for encoding in ("utf-8-sig", "utf-8", "cp1252", "latin-1"):
        try:
            text = content.decode(encoding)
            break
        except UnicodeDecodeError:
            continue
    else:
        raise IngestionError("unable to decode file with any supported encoding")

    sample = text[:4096]
    try:
        dialect = csv.Sniffer().sniff(sample, delimiters=",;\t|")
    except csv.Error:
        dialect = csv.excel

    reader = csv.DictReader(io.StringIO(text), dialect=dialect)
    if not reader.fieldnames or len(reader.fieldnames) < 2:
        raise IngestionError("file does not contain a recognizable header row")

    rows = []
    for row in reader:
        if all(v is None or str(v).strip() == "" for v in row.values()):
            continue  # skip fully blank rows
        rows.append({(k or "").strip(): (v.strip() if isinstance(v, str) else v) for k, v in row.items()})
    if not rows:
        raise IngestionError("file contains no data rows")
    return rows


def parse_excel(content: bytes) -> list[dict[str, Any]]:
    """Parse .xlsx bytes into raw row dicts using the first worksheet."""
    try:
        wb = openpyxl.load_workbook(io.BytesIO(content), read_only=True, data_only=True)
    except Exception as exc:
        raise IngestionError(f"unable to read Excel file: {exc}") from exc

    ws = wb.worksheets[0]
    rows_iter = ws.iter_rows(values_only=True)
    try:
        header = next(rows_iter)
    except StopIteration:
        raise IngestionError("Excel file is empty") from None

    columns = [str(c).strip() if c is not None else f"col_{i}" for i, c in enumerate(header)]
    if all(c.startswith("col_") for c in columns):
        raise IngestionError("Excel file does not contain a recognizable header row")

    rows = []
    for raw in rows_iter:
        if all(v is None or str(v).strip() == "" for v in raw):
            continue
        row = {}
        for i, col in enumerate(columns):
            value = raw[i] if i < len(raw) else None
            isoformat = getattr(value, "isoformat", None)
            if callable(isoformat):
                value = isoformat()
            row[col] = value
        rows.append(row)
    wb.close()
    if not rows:
        raise IngestionError("Excel file contains no data rows")
    return rows


def ingest_file(
    store: ArtifactStore,
    filename: str,
    content_b64: str,
    kind: str,
) -> dict[str, Any]:
    """Ingest a base64-encoded Excel/CSV file into a new dataset.

    kind: "bank" or "ledger" — used for downstream pipeline routing.
    """
    import base64

    try:
        content = base64.b64decode(content_b64, validate=True)
    except Exception as exc:
        raise IngestionError("content is not valid base64") from exc

    if len(content) > MAX_UPLOAD_BYTES:
        raise IngestionError(f"file exceeds maximum size of {MAX_UPLOAD_BYTES // (1024 * 1024)} MB")
    if not content:
        raise IngestionError("file is empty")

    lower = filename.lower()
    if lower.endswith((".xlsx", ".xlsm", ".xltx", ".xltm")):
        rows = parse_excel(content)
        fmt = "excel"
    elif lower.endswith(".xls"):
        raise IngestionError("legacy .xls format is not supported; convert to .xlsx")
    elif lower.endswith(".csv") or lower.endswith(".txt"):
        rows = parse_csv(content)
        fmt = "csv"
    else:
        raise IngestionError(f"unsupported file type: {filename}; expected .xlsx or .csv")

    dataset_id = store.create_dataset(
        kind=kind,
        metadata={
            "filename": filename,
            "format": fmt,
            "row_count": len(rows),
            "columns": list(rows[0].keys()) if rows else [],
        },
    )
    store.put_artifact(dataset_id, "ingested", {"rows": rows})
    return {
        "dataset_id": dataset_id,
        "filename": filename,
        "format": fmt,
        "kind": kind,
        "row_count": len(rows),
        "columns": list(rows[0].keys()),
    }
