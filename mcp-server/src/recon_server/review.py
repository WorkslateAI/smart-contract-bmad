"""Stage 5 (human portion) — review and approval gate.

State machine: PROPOSED -> APPROVED | REJECTED. Terminal states — a decided
entry can never transition again. Every decision requires the run id, the
reviewer's identity and a decision per entry, with an optional comment.
Entries without a recorded decision remain pending. The platform never
posts entries to any ledger — approval only marks entries as approved.

Because storage is in-memory, review/approve/reject calls must reach the
same server process that executed the run; unknown run ids are errors.
"""

from __future__ import annotations

from datetime import UTC, datetime
from typing import Any

from .models import JournalEntryStatus
from .storage import ArtifactStore


def _run_state(store: ArtifactStore, run_id: str) -> str:
    """Derive run state from its entries: approved / rejected / partially_reviewed / pending_review."""
    entries = store.list_journal_entries(run_id)
    if not entries:
        return "pending_review"
    approved = sum(1 for e in entries if e.status == JournalEntryStatus.APPROVED)
    rejected = sum(1 for e in entries if e.status == JournalEntryStatus.REJECTED)
    decided = approved + rejected
    if decided == 0:
        return "pending_review"
    if decided < len(entries):
        return "partially_reviewed"
    if approved == len(entries):
        return "approved"
    if rejected == len(entries):
        return "rejected"
    return "partially_reviewed"


def review_run(store: ArtifactStore, run_id: str) -> dict[str, Any]:
    """Read-only view of a run's exceptions, insights and proposed entries.

    Mutates nothing — a human inspects this before deciding.
    """
    run = store.get_run(run_id)
    if run["status"] != "pending_review" and not run.get("report"):
        raise ValueError(f"run {run_id} has no completed review package (status: {run['status']})")
    entries = [e.to_dict() for e in store.list_journal_entries(run_id)]
    return {
        "run_id": run_id,
        "status": _run_state(store, run_id),
        "exceptions": run["report"]["exceptions"] if run.get("report") else {},
        "insights": run.get("insights"),
        "proposed_entries": [e for e in entries if e["status"] == "proposed"],
        "decided_entries": [e for e in entries if e["status"] != "proposed"],
        "summary": run["report"]["summary"] if run.get("report") else {},
    }


def record_decisions(
    store: ArtifactStore,
    run_id: str,
    reviewer: str,
    decisions: list[dict[str, Any]],
    approve: bool,
) -> dict[str, Any]:
    """Record a named human's decisions on one or more proposed entries.

    decisions: [{"entry_id": ..., "comment": ... (optional), "reason": ... (reject)}]
    Every decision is written to the audit trail with a timestamp. Claude may
    present entries and collect decisions, but each decision must come from
    the human — the tool requires the reviewer identity explicitly.
    """
    if not reviewer or not reviewer.strip():
        raise ValueError("reviewer identity is required — decisions must come from a named human")
    store.get_run(run_id)  # unknown run → KeyError

    action = "approved" if approve else "rejected"
    results = []
    errors = []
    for decision in decisions:
        entry_id = decision.get("entry_id", "")
        comment = decision.get("comment", "") or decision.get("reason", "")
        try:
            entry = store.get_journal_entry(entry_id)
            if entry.run_id != run_id:
                raise ValueError(f"entry {entry_id} does not belong to run {run_id}")
            if entry.status != JournalEntryStatus.PROPOSED:
                raise ValueError(f"entry {entry_id} is already {entry.status.value}; decisions are final")
            if not approve and not comment.strip():
                raise ValueError(f"rejection of entry {entry_id} requires a reason")
            entry.status = JournalEntryStatus.APPROVED if approve else JournalEntryStatus.REJECTED
            entry.reviewer = reviewer
            entry.review_comment = comment
            entry.review_timestamp = datetime.now(UTC).isoformat()
            store.audit.record(
                "journal_entry_approved" if approve else "journal_entry_rejected",
                actor=reviewer,
                run_id=run_id,
                entry_id=entry_id,
                comment=comment,
            )
            results.append(entry.to_dict())
        except Exception as exc:
            errors.append({"entry_id": entry_id, "error": str(exc)})

    return {
        "run_id": run_id,
        "action": action,
        "decided": results,
        "decided_count": len(results),
        "errors": errors,
        "status": _run_state(store, run_id),
        "pending_count": sum(
            1 for e in store.list_journal_entries(run_id) if e.status == JournalEntryStatus.PROPOSED
        ),
    }
