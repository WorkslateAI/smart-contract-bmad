"""Canonical data models for the reconciliation pipeline.

Amounts are held as fixed-point Decimal at the currency's minor-unit
precision, never as binary floating point. Serialized forms use decimal
strings per the unified record model.
"""

from __future__ import annotations

import hashlib
import re
from dataclasses import asdict, dataclass, field
from decimal import Decimal
from enum import StrEnum
from typing import Any

# Currency minor-unit precision for the currencies the platform handles.
# The table exists so precision is explicit rather than assumed.
CURRENCY_MINOR_UNITS: dict[str, int] = {
    "USD": 2, "EUR": 2, "GBP": 2, "CAD": 2, "AUD": 2, "CHF": 2,
    "JPY": 0, "KRW": 0, "BHD": 3, "KWD": 3,
}
DEFAULT_CURRENCY = "USD"


def quantize_amount(value: Decimal, currency: str) -> Decimal:
    """Round a Decimal to the currency's minor-unit precision."""
    units = CURRENCY_MINOR_UNITS.get(currency.upper(), 2)
    return value.quantize(Decimal(1).scaleb(-units))


def decimal_str(value: Decimal, currency: str = DEFAULT_CURRENCY) -> str:
    """Serialize a Decimal as a fixed-point decimal string at currency precision."""
    return format(quantize_amount(value, currency), "f")


def stable_id(prefix: str, *parts: Any, length: int = 12) -> str:
    """Derive a deterministic identifier from content — identical inputs
    always produce the same id, so re-running a stage reproduces datasets."""
    digest = hashlib.sha256("||".join(str(p) for p in parts).encode()).hexdigest()
    return f"{prefix}-{digest[:length]}"


def normalize_whitespace(text: str) -> str:
    """Trim and collapse internal whitespace runs to single spaces."""
    return re.sub(r"\s+", " ", text.strip())


class Direction(StrEnum):
    DEBIT = "debit"
    CREDIT = "credit"


class ValidationStatus(StrEnum):
    VALID = "valid"
    FLAGGED = "flagged"


class MatchStatus(StrEnum):
    MATCHED = "matched"
    UNMATCHED_INVOICE = "unmatched_invoice"
    UNMATCHED_BANK = "unmatched_bank"
    UNMATCHED_LEDGER = "unmatched_ledger"
    DUPLICATE = "duplicate"
    TIMING_DIFFERENCE = "timing_difference"
    OUTSTANDING_DEPOSIT = "outstanding_deposit"
    OUTSTANDING_CHECK = "outstanding_check"


class JournalEntryStatus(StrEnum):
    PROPOSED = "proposed"
    APPROVED = "approved"
    REJECTED = "rejected"


@dataclass
class UnifiedRecord:
    """Standardized financial transaction per the unified record model.

    Every record traces back to a source file and a location within it.
    Amount fields are Decimal; to_dict serializes them as decimal strings.
    """

    record_id: str
    source_type: str  # "invoice" | "bank" | "ledger"
    source_file_id: str
    source_location: dict[str, Any]  # {sheet, row} or {page, line}
    transaction_date: str  # ISO 8601 YYYY-MM-DD
    currency: str  # ISO 4217
    amount: Decimal  # unsigned magnitude at minor-unit precision
    debit: Decimal | None  # source's own debit as stated
    credit: Decimal | None  # source's own credit as stated
    signed_amount: Decimal  # single declared perspective: positive = money in
    reference: str
    description_raw: str
    description_normalized: str
    source_attributes: dict[str, Any] = field(default_factory=dict)
    extraction: dict[str, Any] = field(default_factory=dict)  # {method, confidence}
    validation: dict[str, Any] = field(default_factory=lambda: {"status": "valid", "issues": []})
    duplicate_group_id: str | None = None
    category: str = "uncategorized"
    category_basis: str = ""

    def to_dict(self) -> dict[str, Any]:
        data = asdict(self)
        data["amount"] = decimal_str(self.amount, self.currency)
        data["debit"] = decimal_str(self.debit, self.currency) if self.debit is not None else None
        data["credit"] = decimal_str(self.credit, self.currency) if self.credit is not None else None
        data["signed_amount"] = decimal_str(self.signed_amount, self.currency)
        return data


@dataclass
class RejectedRecord:
    """A record rejected from the dataset — reported, never silently dropped."""

    source_file_id: str
    source_location: dict[str, Any]
    reason: str
    raw: dict[str, Any]

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)


@dataclass
class JournalEntry:
    entry_id: str
    status: JournalEntryStatus
    entry_type: str  # e.g. "bank_fee", "outstanding_deposit", "correction"
    lines: list[dict[str, Any]]  # [{account, debit, credit, memo}]
    justification: str
    transaction_refs: list[str]
    run_id: str = ""
    reviewer: str = ""
    review_comment: str = ""
    review_timestamp: str = ""

    def to_dict(self) -> dict[str, Any]:
        data = asdict(self)
        data["status"] = self.status.value
        return data
