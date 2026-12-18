"""Stage 1 (ingestion) — raw financial file intake from file references.

Files reach the server as references (paths or file:// URIs) the server can
read, or as inline base64 content (preferably a self-describing data URI).
Supports XLSX, CSV and PDF. Original files are never modified. Every
extracted row carries its source file reference and a location within it
(sheet/row for XLSX, row for CSV, page/line for PDF).

PDF extraction is text-based; values carry an extraction confidence below
1.0 so downstream validation can flag them for the reviewer. Image-only
(scanned) PDFs yield no text and are rejected with a reason.
"""

from __future__ import annotations

import base64
import binascii
import csv
import io
import json
import re
from pathlib import Path
from typing import Any
from urllib.parse import unquote, urlparse

import openpyxl
from pypdf import PdfReader

from .models import stable_id
from .storage import MAX_UPLOAD_BYTES

PDF_EXTRACTION_CONFIDENCE = 0.8

MEDIA_TYPE_SUFFIXES = {
    "text/csv": ".csv",
    "text/plain": ".txt",
    "application/pdf": ".pdf",
    "application/vnd.ms-excel": ".xlsx",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet": ".xlsx",
}


class IngestionError(Exception):
    """Structured ingestion failure."""


def _validate_content(reference: str, content: bytes) -> None:
    if not content:
        raise IngestionError(f"file is empty: {reference}")
    if len(content) > MAX_UPLOAD_BYTES:
        raise IngestionError(f"file exceeds maximum size of {MAX_UPLOAD_BYTES // (1024 * 1024)} MB: {reference}")


def _sniff_content_suffix(content: bytes) -> str | None:
    """Infer the supported file suffix for inline content when no filename exists."""
    if content.startswith(b"%PDF-"):
        return ".pdf"
    if content.startswith((b"PK\x03\x04", b"PK\x05\x06", b"PK\x07\x08")):
        return ".xlsx"
    for encoding in ("utf-8-sig", "utf-8", "cp1252", "latin-1"):
        try:
            text = content.decode(encoding)
            break
        except UnicodeDecodeError:
            continue
    else:
        return None
    lines = [line for line in text.splitlines() if line.strip()]
    if len(lines) >= 2 and any(delimiter in lines[0] for delimiter in (",", ";", "\t", "|")):
        return ".csv"
    return None


def _decode_base64_payload(payload: str, source: str) -> bytes:
    compact = "".join(payload.split())
    try:
        return base64.b64decode(compact, validate=True)
    except (binascii.Error, ValueError) as exc:
        raise IngestionError(f"invalid base64 content in {source}") from exc


def _inline_path(filename: Any, content: bytes, media_type: str = "") -> Path:
    if filename is not None and not isinstance(filename, str):
        raise IngestionError(f"inline content filename must be a string; got {type(filename).__name__}")
    raw_name = Path(unquote(filename or "")).name
    if raw_name and Path(raw_name).suffix:
        return Path(raw_name)
    suffix = _sniff_content_suffix(content) or MEDIA_TYPE_SUFFIXES.get(media_type, "") or ".bin"
    return Path(f"{raw_name or 'inline-content'}{suffix}")


def _decode_data_uri(reference: str) -> tuple[Path, bytes] | None:
    if not reference.lower().startswith("data:"):
        return None
    header, separator, payload = reference.partition(",")
    if not separator:
        raise IngestionError("data URI is missing its comma separator")
    metadata = [part.strip() for part in header[5:].split(";")]
    media_type = metadata[0].lower()
    parameters = metadata[1:] if len(metadata) > 1 else []
    if "base64" not in {part.lower() for part in parameters}:
        raise IngestionError("data URI content must be base64-encoded")

    filename = None
    for parameter in parameters:
        key, equals, value = parameter.partition("=")
        if equals and key.strip().lower() in {"name", "filename"}:
            filename = value.strip().strip('"')
    content = _decode_base64_payload(unquote(payload), "data URI")
    return _inline_path(filename, content, media_type), content


def _decode_json_inline_reference(reference: str) -> tuple[Path, bytes] | None:
    stripped = reference.strip()
    if not stripped.startswith("{"):
        return None
    try:
        value = json.loads(stripped)
    except json.JSONDecodeError:
        return None
    if not isinstance(value, dict) or "content_base64" not in value:
        return None
    encoded = value["content_base64"]
    if not isinstance(encoded, str) or not encoded.strip():
        raise IngestionError("inline content_base64 must be a non-empty string")
    content = _decode_base64_payload(encoded, "inline JSON reference")
    filename = value.get("filename", value.get("name"))
    return _inline_path(filename, content), content


def _decode_bare_base64_reference(reference: str) -> tuple[Path, bytes] | None:
    compact = "".join(reference.split())
    if len(compact) < 32 or len(compact) % 4 or not re.fullmatch(r"[A-Za-z0-9+/]*={0,2}", compact):
        return None
    try:
        content = base64.b64decode(compact, validate=True)
    except (binascii.Error, ValueError):
        return None
    suffix = _sniff_content_suffix(content)
    if suffix is None:
        return None
    return Path(f"inline-content{suffix}"), content


def decode_inline_reference(reference: str) -> tuple[Path, bytes] | None:
    """Decode supported inline base64 references, returning a virtual path and bytes.

    Supported forms are a data URI (recommended), a JSON object string with
    ``filename`` and ``content_base64``, or bare base64 whose decoded bytes are
    recognizably XLSX, CSV or PDF. Returns None for ordinary filesystem paths.
    """
    for decoder in (_decode_data_uri, _decode_json_inline_reference, _decode_bare_base64_reference):
        decoded = decoder(reference)
        if decoded is not None:
            path, content = decoded
            _validate_content(reference, content)
            return path, content
    return None


def _resolve_relative_reference(path: Path) -> Path:
    """Resolve relative references against cwd, then the mcp-server root."""
    if path.is_absolute() or path.exists():
        return path
    project_root = Path(__file__).resolve().parents[2]
    project_candidate = project_root / path
    if project_candidate.exists():
        return project_candidate
    return path


def resolve_reference(reference: str) -> Path:
    """Resolve a file reference (filesystem path or file:// URI) to a Path."""
    if reference.startswith("file://"):
        parsed = urlparse(reference)
        path = Path(unquote(parsed.path.lstrip("/"))) if parsed.netloc == "" else Path(unquote(parsed.path))
        # Windows file URIs: file:///C:/... → strip the leading slash before drive letter
        text = unquote(parsed.path)
        if re.match(r"^/[A-Za-z]:/", text):
            path = Path(text[1:])
        return path
    return _resolve_relative_reference(Path(reference).expanduser())


def _read_reference(reference: str) -> tuple[Path, bytes, bool]:
    inline = decode_inline_reference(reference)
    if inline is not None:
        path, content = inline
        return path, content, True

    path = resolve_reference(reference)
    if not path.exists():
        raise IngestionError(f"file not found: {reference}")
    if not path.is_file():
        raise IngestionError(f"reference is not a file: {reference}")
    content = path.read_bytes()
    _validate_content(reference, content)
    return path, content, False


def read_reference(reference: str) -> tuple[Path, bytes]:
    path, content, _ = _read_reference(reference)
    return path, content


def parse_csv(content: bytes) -> list[dict[str, Any]]:
    """Parse CSV bytes into raw rows with source locations (row numbers)."""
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
    for line_num, row in enumerate(reader, start=2):  # header is line 1
        if all(v is None or str(v).strip() == "" for v in row.values()):
            continue
        rows.append({
            "location": {"row": line_num},
            "columns": {(k or "").strip(): v for k, v in row.items()},
        })
    if not rows:
        raise IngestionError("file contains no data rows")
    return rows


def parse_excel(content: bytes) -> list[dict[str, Any]]:
    """Parse .xlsx bytes into raw rows with sheet/row source locations."""
    try:
        wb = openpyxl.load_workbook(io.BytesIO(content), read_only=True, data_only=True)
    except Exception as exc:
        raise IngestionError(f"unable to read Excel file: {exc}") from exc

    rows: list[dict[str, Any]] = []
    for ws in wb.worksheets:
        rows_iter = ws.iter_rows(values_only=True)
        try:
            header = next(rows_iter)
        except StopIteration:
            continue
        columns = [str(c).strip() if c is not None else f"col_{i}" for i, c in enumerate(header)]
        if all(c.startswith("col_") for c in columns):
            continue
        for row_num, raw in enumerate(rows_iter, start=2):
            if all(v is None or str(v).strip() == "" for v in raw):
                continue
            row = {}
            for i, col in enumerate(columns):
                value = raw[i] if i < len(raw) else None
                isoformat = getattr(value, "isoformat", None)
                if callable(isoformat):
                    value = isoformat()
                row[col] = value
            rows.append({"location": {"sheet": ws.title, "row": row_num}, "columns": row})
    wb.close()
    if not rows:
        raise IngestionError("Excel file contains no data rows")
    return rows


def parse_pdf(content: bytes) -> list[dict[str, Any]]:
    """Extract text lines from a text-based PDF.

    Lines are returned with page/line locations. Scanned or image-only PDFs
    produce no text and are rejected with a reason — no OCR is attempted.
    """
    try:
        reader = PdfReader(io.BytesIO(content))
    except Exception as exc:
        raise IngestionError(f"unable to read PDF file: {exc}") from exc

    rows: list[dict[str, Any]] = []
    for page_num, page in enumerate(reader.pages, start=1):
        try:
            text = page.extract_text() or ""
        except Exception:
            text = ""
        for line_num, line in enumerate(text.splitlines(), start=1):
            stripped = line.strip()
            if stripped:
                rows.append({"location": {"page": page_num, "line": line_num}, "text": stripped})
    if not rows:
        raise IngestionError(
            "PDF contains no extractable text; scanned or image-only PDFs are not supported without OCR"
        )
    return rows


def ingest_file(reference: str, kind: str) -> dict[str, Any]:
    """Ingest one file reference into raw rows. Never modifies the source file.

    kind: "invoice" | "bank" | "ledger" — the client-declared source group.
    Returns the file's stable id, format, rows with locations, and metadata.
    """
    path, content, inline = _read_reference(reference)
    lower = path.name.lower()
    if lower.endswith((".xlsx", ".xlsm", ".xltx", ".xltm")):
        rows = parse_excel(content)
        fmt = "xlsx"
    elif lower.endswith(".xls"):
        raise IngestionError("legacy .xls format is not supported; convert to .xlsx")
    elif lower.endswith((".csv", ".txt")):
        rows = parse_csv(content)
        fmt = "csv"
    elif lower.endswith(".pdf"):
        rows = parse_pdf(content)
        fmt = "pdf"
    else:
        raise IngestionError(f"unsupported file type: {path.name}; expected .xlsx, .csv or .pdf")

    file_id = stable_id("file", reference, len(content))
    confidence = PDF_EXTRACTION_CONFIDENCE if fmt == "pdf" else 1.0
    display_reference = f"inline:{path.name}" if inline else reference
    return {
        "file_id": file_id,
        "reference": display_reference,
        "filename": path.name,
        "format": fmt,
        "kind": kind,
        "row_count": len(rows),
        "rows": rows,
        "extraction": {"method": fmt, "confidence": confidence},
    }


def ingest_group(references: list[str], kind: str) -> dict[str, Any]:
    """Ingest all files in one declared source group.

    The client states which group each file belongs to; files that fail to
    parse are reported as file-level rejections rather than silently skipped.
    """
    files: list[dict[str, Any]] = []
    file_errors: list[dict[str, Any]] = []
    for reference in references:
        try:
            files.append(ingest_file(reference, kind))
        except IngestionError as exc:
            file_errors.append({"reference": reference, "reason": str(exc)})
    return {
        "kind": kind,
        "files": files,
        "file_errors": file_errors,
        "file_count": len(files),
    }
