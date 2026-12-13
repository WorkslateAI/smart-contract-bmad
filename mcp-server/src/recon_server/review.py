"""Human review and approval workflow for proposed journal entries.

State machine: PROPOSED -> APPROVED | REJECTED.  Terminal states — an
approved or rejected entry can never transition again, guaranteeing that
unapproved entries can never be exported as final.
"""

from __future__ import annotations

from datetime import UTC, datetime
from typing import Any

from .models import JournalEntryStatus
from .storage import ArtifactStore


def review_queue(store: ArtifactStore) -> dict[str, Any]:
    """List journal entries pending review with their justifications."""
    pending = []
    decided = []
    for entry in store.list_journal_entries():
        record = entry.to_dict()
        if entry.status == JournalEntryStatus.PROPOSED:
            pending.append(record)
        else:
            decided.append(record)
    return {"pending": pending, "decided": decided, "pending_count": len(pending)}


def approve_entry(store: ArtifactStore, entry_id: str, reviewer: str, comment: str = "") -> dict[str, Any]:
    if not reviewer.strip():
        raise ValueError("reviewer identity is required")
    entry = store.get_journal_entry(entry_id)
    if entry.status != JournalEntryStatus.PROPOSED:
        raise ValueError(f"entry {entry_id} is already {entry.status.value}; decisions are final")
    entry.status = JournalEntryStatus.APPROVED
    entry.reviewer = reviewer
    entry.review_comment = comment
    entry.review_timestamp = datetime.now(UTC).isoformat()
    store.audit.record("journal_entry_approved", actor=reviewer, entry_id=entry_id, comment=comment)
    return entry.to_dict()


def reject_entry(store: ArtifactStore, entry_id: str, reviewer: str, reason: str) -> dict[str, Any]:
    if not reviewer.strip():
        raise ValueError("reviewer identity is required")
    if not reason.strip():
        raise ValueError("rejection reason is required")
    entry = store.get_journal_entry(entry_id)
    if entry.status != JournalEntryStatus.PROPOSED:
        raise ValueError(f"entry {entry_id} is already {entry.status.value}; decisions are final")
    entry.status = JournalEntryStatus.REJECTED
    entry.reviewer = reviewer
    entry.review_comment = reason
    entry.review_timestamp = datetime.now(UTC).isoformat()
    store.audit.record("journal_entry_rejected", actor=reviewer, entry_id=entry_id, reason=reason)
    return entry.to_dict()


def export_approved_entries(store: ArtifactStore) -> dict[str, Any]:
    """Export only APPROVED entries. Proposed/rejected entries can never appear here."""
    approved = [e.to_dict() for e in store.list_journal_entries() if e.status == JournalEntryStatus.APPROVED]
    store.audit.record("journal_entries_exported", count=len(approved))
    return {"exported_count": len(approved), "entries": approved}
