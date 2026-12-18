"""Stage 1 (standardization) — unified transaction data model.

Maps raw ingested rows from invoices, bank statements and ledger exports
into UnifiedRecords. Deterministic: re-running on the same files and
configuration produces identical datasets (stable content-derived ids).

Debit/credit convention normalization: bank and ledger sources use opposite
conventions for the same cash movement. Each record keeps the source's own
debit and credit as stated, plus a signed_amount from a single declared
perspective (positive = money in). The conversion rule per source is
recorded in the extraction metadata. This is normalization only — no
matching happens here.
"""

from __future__ import annotations

import re
from datetime import datetime
from decimal import Decimal, InvalidOperation
from typing import Any

from .models import (
    DEFAULT_CURRENCY,
    RejectedRecord,
    UnifiedRecord,
    normalize_whitespace,
    quantize_amount,
    stable_id,
)

# Conversion rules recorded in extraction metadata. Perspective: positive
# signed_amount means money in.
SIGN_CONVENTIONS = {
    "invoice": "invoice totals are positive money-in (receivable); signed_amount = +amount",
    "bank": "bank credits are money in; signed_amount = credit - debit",
    "ledger": "ledger debits to cash are money in; signed_amount = debit - credit",
}

_COLUMN_ALIASES: dict[str, list[str]] = {
    "date": ["date", "transaction date", "posted date", "posting date", "value date", "txn date", "invoice date"],
    "amount": ["amount", "amt", "value", "transaction amount", "sum", "total", "total amount"],
    "debit": ["debit", "debit amount", "withdrawal", "withdrawals", "money out", "paid out"],
    "credit": ["credit", "credit amount", "deposit", "deposits", "money in", "paid in"],
    "reference": ["reference", "ref", "check number", "cheque", "transaction id", "confirmation", "doc number",
                  "invoice number", "invoice no", "inv no", "journal id"],
    "description": ["description", "memo", "narrative", "details", "payee", "particulars", "account description"],
    "account": ["account", "account number", "acct", "gl account", "ledger account"],
    "currency": ["currency", "curr", "ccy"],
}

_DATE_FORMATS = [
    "%Y-%m-%d", "%m/%d/%Y", "%d/%m/%Y", "%m-%d-%Y", "%d-%m-%Y",
    "%Y/%m/%d", "%d %b %Y", "%d %B %Y", "%m/%d/%y", "%d/%m/%y",
]

_ISO4217 = re.compile(r"^[A-Z]{3}$")


def _norm(name: str) -> str:
    return re.sub(r"\s+", " ", str(name).strip().lower())


def detect_mapping(columns: list[str]) -> dict[str, str]:
    """Best-effort automatic column mapping from header names."""
    mapping: dict[str, str] = {}
    lowered = {_norm(c): c for c in columns}
    for field, aliases in _COLUMN_ALIASES.items():
        for alias in aliases:
            if alias in lowered:
                mapping[field] = lowered[alias]
                break
        else:
            for c in columns:
                cn = _norm(c)
                if any(alias in cn or cn in alias for alias in aliases if len(alias) > 3):
                    mapping[field] = c
                    break
    return mapping


def normalize_date(value: Any) -> str:
    """Normalize assorted date representations to ISO 8601 YYYY-MM-DD."""
    if isinstance(value, datetime):
        return value.date().isoformat()
    text = str(value).strip()
    if not text:
        raise ValueError("empty date")
    iso_match = re.match(r"^(\d{4}-\d{2}-\d{2})([T ].*)?$", text)
    if iso_match:
        return iso_match.group(1)
    for fmt in _DATE_FORMATS:
        try:
            return datetime.strptime(text, fmt).date().isoformat()
        except ValueError:
            continue
    raise ValueError(f"unrecognized date format: {text!r}")


def parse_amount(value: Any) -> Decimal:
    """Parse an amount into Decimal — never binary floating point."""
    if isinstance(value, Decimal):
        return value
    if isinstance(value, int):
        return Decimal(value)
    if isinstance(value, float):
        # float input comes from spreadsheet cells; convert via repr to
        # avoid binary floating point artifacts
        return Decimal(repr(value))
    text = str(value).strip()
    if not text:
        raise ValueError("empty amount")
    negative = False
    if text.startswith("(") and text.endswith(")"):
        negative = True
        text = text[1:-1]
    text = text.replace(",", "").replace("$", "").replace("£", "").replace("€", "").strip()
    if text.startswith("-"):
        negative = True
        text = text[1:].strip()
    try:
        number = Decimal(text)
    except InvalidOperation as exc:
        raise ValueError(f"invalid amount: {value!r}") from exc
    return -number if negative else number


def _decimal_or_none(value: Decimal) -> Decimal | None:
    return value if value != 0 else None


def standardize_row(
    columns: dict[str, Any],
    mapping: dict[str, str],
    source_type: str,
    file_id: str,
    location: dict[str, Any],
    extraction: dict[str, Any],
    declared_currency: str | None = None,
) -> UnifiedRecord:
    """Map one raw row into a UnifiedRecord. Raises ValueError with the
    reason when the row is malformed or invalid."""
    if "date" not in mapping:
        raise ValueError("no date column mapped")
    date = normalize_date(columns.get(mapping["date"], ""))

    debit = credit = Decimal(0)
    if "amount" in mapping and mapping.get("amount") in columns and columns.get(mapping["amount"]) not in (None, ""):
        value = parse_amount(columns[mapping["amount"]])
        if value >= 0:
            credit = value
        else:
            debit = abs(value)
    else:
        if "debit" in mapping:
            raw_d = columns.get(mapping["debit"])
            if raw_d not in (None, ""):
                debit = abs(parse_amount(raw_d))
        if "credit" in mapping:
            raw_c = columns.get(mapping["credit"])
            if raw_c not in (None, ""):
                credit = abs(parse_amount(raw_c))

    if debit and credit:
        raise ValueError("row has both debit and credit populated")
    if not debit and not credit:
        raise ValueError("row has zero/empty amount")

    amount = debit or credit

    # currency: row value wins when present and valid, else declared/default
    currency = DEFAULT_CURRENCY
    if declared_currency:
        currency = declared_currency.upper()
    if "currency" in mapping:
        raw_cur = str(columns.get(mapping["currency"], "") or "").strip().upper()
        if raw_cur:
            currency = raw_cur
    if not _ISO4217.match(currency):
        raise ValueError(f"invalid currency code: {currency!r}")

    amount = quantize_amount(amount, currency)
    debit_q = quantize_amount(debit, currency) if debit else None
    credit_q = quantize_amount(credit, currency) if credit else None

    # signed_amount per the source's conversion rule — positive means money in
    if source_type == "invoice":
        signed = amount
    elif source_type == "bank":
        signed = credit - debit
    else:  # ledger
        signed = debit - credit

    description_raw = str(columns.get(mapping.get("description", ""), "") or "")
    reference = str(columns.get(mapping.get("reference", ""), "") or "").strip()

    # type-specific fields are preserved in source_attributes
    known = {mapping.get(f) for f in ("date", "amount", "debit", "credit", "reference", "description", "currency")}
    source_attributes = {k: v for k, v in columns.items() if k not in known and v not in (None, "")}

    issues: list[dict[str, str]] = []
    if extraction.get("confidence", 1.0) < 1.0:
        issues.append({
            "type": "low_extraction_confidence",
            "detail": f"extracted from {extraction.get('method')} with confidence {extraction.get('confidence')}",
        })
    if declared_currency and currency != declared_currency.upper():
        issues.append({
            "type": "currency_mismatch",
            "detail": f"record currency {currency} differs from declared {declared_currency.upper()}",
        })

    record_id = stable_id(
        "rec", file_id, location.get("sheet", ""), location.get("page", ""),
        location.get("row", ""), location.get("line", ""), date, str(amount), reference,
    )

    return UnifiedRecord(
        record_id=record_id,
        source_type=source_type,
        source_file_id=file_id,
        source_location=location,
        transaction_date=date,
        currency=currency,
        amount=amount,
        debit=debit_q,
        credit=credit_q,
        signed_amount=quantize_amount(signed, currency),
        reference=reference,
        description_raw=description_raw,
        description_normalized=normalize_whitespace(description_raw),
        source_attributes=source_attributes,
        extraction=dict(extraction),
        validation={"status": "flagged" if issues else "valid", "issues": issues},
    )


def standardize_group(
    ingested: dict[str, Any],
    declared_currency: str | None = None,
    column_mappings: dict[str, dict[str, str]] | None = None,
) -> dict[str, Any]:
    """Standardize all files of one ingested source group into UnifiedRecords.

    Rejected records are excluded but reported with reason and source
    location. Suspected duplicates are flagged and kept with a shared
    duplicate-group id. Returns records sorted for determinism.
    """
    records: list[UnifiedRecord] = []
    rejected: list[RejectedRecord] = []

    for file in ingested["files"]:
        file_id = file["file_id"]
        extraction = file["extraction"]
        # PDF text lines are parsed heuristically; each line that looks
        # like a transaction (date + amount) becomes a row
        rows = _pdf_rows(file) if file["format"] == "pdf" else file["rows"]

        for row in rows:
            location = row["location"]
            columns = row["columns"]
            mapping = (column_mappings or {}).get(file_id) or detect_mapping(list(columns.keys()))
            try:
                record = standardize_row(
                    columns, mapping, ingested["kind"], file_id, location, extraction, declared_currency
                )
                records.append(record)
            except Exception as exc:
                rejected.append(RejectedRecord(
                    source_file_id=file_id, source_location=location, reason=str(exc), raw=dict(columns),
                ))

    # duplicate detection — flag and keep, never remove; shared group id
    seen: dict[tuple[str, str, str], list[UnifiedRecord]] = {}
    for rec in records:
        key = (str(rec.amount), rec.transaction_date, rec.reference.lower())
        seen.setdefault(key, []).append(rec)
    for group in seen.values():
        if len(group) > 1:
            group_id = stable_id("dup", *sorted(r.record_id for r in group))
            for rec in group:
                rec.duplicate_group_id = group_id
                rec.validation["issues"].append({
                    "type": "suspected_duplicate",
                    "detail": (
                        f"shares amount, date and reference with {len(group) - 1} "
                        f"other record(s); group {group_id}"
                    ),
                })
                rec.validation["status"] = "flagged"

    records.sort(key=lambda r: (r.transaction_date, r.record_id))
    return {
        "kind": ingested["kind"],
        "records": records,
        "rejected": rejected,
        "record_count": len(records),
        "rejected_count": len(rejected),
        "sign_convention": SIGN_CONVENTIONS[ingested["kind"]],
    }


# --- PDF heuristics ------------------------------------------------------

_PDF_LINE = re.compile(
    r"(?P<date>\d{4}-\d{2}-\d{2}|\d{2}/\d{2}/\d{4})\s+(?P<desc>.+?)\s+(?P<amount>\(?-?[\d,]+\.\d{2}\)?)\s*$"
)


def _pdf_rows(file: dict[str, Any]) -> list[dict[str, Any]]:
    """Parse PDF text lines into column-shaped rows where possible.

    Lines matching 'date description amount' become rows; other lines are
    ignored (headers, footers). Values carry the file's extraction
    confidence, so low-confidence flags surface downstream.
    """
    rows = []
    for item in file["rows"]:
        match = _PDF_LINE.match(item["text"])
        if match:
            rows.append({
                "location": item["location"],
                "columns": {
                    "Date": match.group("date"),
                    "Description": match.group("desc").strip(),
                    "Amount": match.group("amount"),
                },
            })
    return rows
