"""Canonical data models for the reconciliation pipeline."""

from __future__ import annotations

from dataclasses import dataclass, field, asdict
from enum import Enum
from typing import Any


class Direction(str, Enum):
    DEBIT = "debit"
    CREDIT = "credit"


class MatchStatus(str, Enum):
    MATCHED = "matched"
    UNMATCHED_BANK = "unmatched_bank"
    UNMATCHED_LEDGER = "unmatched_ledger"
    DUPLICATE = "duplicate"
    TIMING_DIFFERENCE = "timing_difference"
    OUTSTANDING_DEPOSIT = "outstanding_deposit"
    OUTSTANDING_CHECK = "outstanding_check"


class JournalEntryStatus(str, Enum):
    PROPOSED = "proposed"
    APPROVED = "approved"
    REJECTED = "rejected"


@dataclass
class RawRecord:
    """A raw transaction row preserving all original columns."""

    row_index: int
    columns: dict[str, Any]


@dataclass
class CanonicalTransaction:
    """Standardized transaction in the canonical schema."""

    transaction_id: str
    source: str  # "bank" or "ledger"
    date: str  # ISO 8601 date (YYYY-MM-DD)
    amount: float  # always positive; direction carries sign semantics
    direction: Direction
    reference: str
    description: str
    account: str = ""
    category: str = "uncategorized"
    category_basis: str = ""
    original: dict[str, Any] = field(default_factory=dict)

    def to_dict(self) -> dict[str, Any]:
        data = asdict(self)
        data["direction"] = self.direction.value
        return data


@dataclass
class QuarantinedRecord:
    row_index: int
    source: str
    reason: str
    columns: dict[str, Any]


@dataclass
class JournalEntry:
    entry_id: str
    status: JournalEntryStatus
    entry_type: str  # e.g. "bank_fee", "outstanding_deposit", "correction"
    lines: list[dict[str, Any]]  # [{account, debit, credit, memo}]
    justification: str
    transaction_refs: list[str]
    reviewer: str = ""
    review_comment: str = ""
    review_timestamp: str = ""

    def to_dict(self) -> dict[str, Any]:
        data = asdict(self)
        data["status"] = self.status.value
        return data
