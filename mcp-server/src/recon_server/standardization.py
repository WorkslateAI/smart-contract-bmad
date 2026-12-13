"""Stage 2 — Transaction standardization into the canonical schema."""

from __future__ import annotations

import re
import uuid
from datetime import datetime
from typing import Any

from .models import CanonicalTransaction, Direction, QuarantinedRecord
from .storage import ArtifactStore

# Heuristic column aliases used when no explicit mapping is supplied.
_COLUMN_ALIASES: dict[str, list[str]] = {
    "date": ["date", "transaction date", "posted date", "posting date", "value date", "txn date"],
    "amount": ["amount", "amt", "value", "transaction amount", "sum"],
    "debit": ["debit", "debit amount", "withdrawal", "withdrawals", "money out", "paid out"],
    "credit": ["credit", "credit amount", "deposit", "deposits", "money in", "paid in"],
    "reference": ["reference", "ref", "check number", "cheque", "transaction id", "confirmation", "doc number"],
    "description": ["description", "memo", "narrative", "details", "payee", "particulars"],
    "account": ["account", "account number", "acct", "gl account", "ledger account"],
}

_DATE_FORMATS = [
    "%Y-%m-%d",
    "%m/%d/%Y",
    "%d/%m/%Y",
    "%m-%d-%Y",
    "%d-%m-%Y",
    "%Y/%m/%d",
    "%d %b %Y",
    "%d %B %Y",
    "%m/%d/%y",
    "%d/%m/%y",
]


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
            # partial containment fallback
            for c in columns:
                cn = _norm(c)
                if any(alias in cn or cn in alias for alias in aliases if len(alias) > 3):
                    mapping[field] = c
                    break
    return mapping


def normalize_date(value: Any) -> str:
    """Normalize assorted date representations to ISO YYYY-MM-DD."""
    if isinstance(value, datetime):
        return value.date().isoformat()
    text = str(value).strip()
    if not text:
        raise ValueError("empty date")
    # ISO datetime with time component
    iso_match = re.match(r"^(\d{4}-\d{2}-\d{2})([T ].*)?$", text)
    if iso_match:
        return iso_match.group(1)
    for fmt in _DATE_FORMATS:
        try:
            return datetime.strptime(text, fmt).date().isoformat()
        except ValueError:
            continue
    raise ValueError(f"unrecognized date format: {text!r}")


def _parse_amount(value: Any) -> float:
    if isinstance(value, (int, float)):
        return float(value)
    text = str(value).strip()
    if not text:
        raise ValueError("empty amount")
    negative = False
    # accounting-style parentheses negative: (1,234.56)
    if text.startswith("(") and text.endswith(")"):
        negative = True
        text = text[1:-1]
    text = text.replace(",", "").replace("$", "").replace("£", "").replace("€", "").strip()
    if text.startswith("-"):
        negative = True
        text = text[1:].strip()
    number = float(text)
    return -number if negative else number


def standardize_dataset(
    store: ArtifactStore,
    dataset_id: str,
    source: str,
    column_mapping: dict[str, str] | None = None,
) -> dict[str, Any]:
    """Map ingested rows into canonical transactions.

    Amount sign normalization: a single signed 'amount' column is split into
    positive amount + direction; separate debit/credit columns determine
    direction by which column is populated.
    """
    dataset = store.get_dataset(dataset_id)
    artifact = dataset["artifacts"].get("ingested")
    if artifact is None:
        raise ValueError(f"dataset {dataset_id} has no ingested artifact")

    rows: list[dict[str, Any]] = artifact["rows"]
    columns = list(rows[0].keys()) if rows else []
    mapping = column_mapping or detect_mapping(columns)

    if "date" not in mapping:
        raise ValueError(f"unable to map a date column from: {columns}")
    if "amount" not in mapping and not ("debit" in mapping or "credit" in mapping):
        raise ValueError(f"unable to map amount/debit/credit columns from: {columns}")

    transactions: list[CanonicalTransaction] = []
    quarantined: list[QuarantinedRecord] = []

    for idx, row in enumerate(rows):
        try:
            date = normalize_date(row.get(mapping["date"], ""))

            debit = credit = 0.0
            if "amount" in mapping and mapping.get("amount") in row:
                value = _parse_amount(row[mapping["amount"]])
                if value >= 0:
                    credit = value
                else:
                    debit = abs(value)
            else:
                if "debit" in mapping:
                    raw_d = row.get(mapping["debit"])
                    if raw_d not in (None, ""):
                        debit = abs(_parse_amount(raw_d))
                if "credit" in mapping:
                    raw_c = row.get(mapping["credit"])
                    if raw_c not in (None, ""):
                        credit = abs(_parse_amount(raw_c))

            if debit and credit:
                raise ValueError("row has both debit and credit populated")
            if not debit and not credit:
                raise ValueError("row has zero/empty amount")

            direction = Direction.DEBIT if debit else Direction.CREDIT
            amount = debit or credit

            txn = CanonicalTransaction(
                transaction_id=f"txn-{uuid.uuid4().hex[:10]}",
                source=source,
                date=date,
                amount=amount,
                direction=direction,
                reference=str(row.get(mapping.get("reference", ""), "") or "").strip(),
                description=str(row.get(mapping.get("description", ""), "") or "").strip(),
                account=str(row.get(mapping.get("account", ""), "") or "").strip(),
                original=row,
            )
            transactions.append(txn)
        except Exception as exc:
            quarantined.append(
                QuarantinedRecord(row_index=idx, source=source, reason=str(exc), columns=dict(row))
            )

    artifact_out = {
        "source": source,
        "column_mapping": mapping,
        "transactions": [t.to_dict() for t in transactions],
        "quarantined": [
            {"row_index": q.row_index, "source": q.source, "reason": q.reason, "columns": q.columns}
            for q in quarantined
        ],
    }
    store.put_artifact(dataset_id, "standardized", artifact_out)
    store.audit.record(
        "standardization_completed",
        dataset_id=dataset_id,
        transaction_count=len(transactions),
        quarantined_count=len(quarantined),
    )
    return {
        "dataset_id": dataset_id,
        "source": source,
        "column_mapping": mapping,
        "transaction_count": len(transactions),
        "quarantined_count": len(quarantined),
        "quarantined": artifact_out["quarantined"],
    }
