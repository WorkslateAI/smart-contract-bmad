"""In-memory artifact store with immutable audit trail.

Datasets, pipeline artifacts, reconciliation runs, journal entries and
audit records exist only for the lifetime of the server process. Because
state does not survive a restart, review and approve calls must reach the
same process that executed the run.
"""

from __future__ import annotations

import json
import threading
from dataclasses import dataclass, field
from datetime import UTC, datetime
from typing import Any

from .models import stable_id

MAX_UPLOAD_BYTES = 20 * 1024 * 1024  # 20 MB per-file guard


def _now() -> str:
    return datetime.now(UTC).isoformat()


@dataclass
class AuditRecord:
    seq: int
    timestamp: str
    event: str
    actor: str
    details: dict[str, Any] = field(default_factory=dict)


class AuditTrail:
    """Append-only, immutable audit log."""

    def __init__(self) -> None:
        self._records: list[AuditRecord] = []
        self._lock = threading.Lock()
        self._seq = 0

    def record(self, event: str, actor: str = "system", run_id: str | None = None, **details: Any) -> None:
        with self._lock:
            self._seq += 1
            if run_id is not None:
                details["run_id"] = run_id
            self._records.append(
                AuditRecord(seq=self._seq, timestamp=_now(), event=event, actor=actor, details=details)
            )

    def query(self, event: str | None = None, run_id: str | None = None) -> list[dict[str, Any]]:
        with self._lock:
            records = list(self._records)
        if event:
            records = [r for r in records if r.event == event]
        if run_id:
            records = [r for r in records if r.details.get("run_id") == run_id]
        return [
            {"seq": r.seq, "timestamp": r.timestamp, "event": r.event, "actor": r.actor, "details": r.details}
            for r in records
        ]


class ArtifactStore:
    """Stores pipeline artifacts keyed by run identifiers."""

    def __init__(self) -> None:
        self._runs: dict[str, dict[str, Any]] = {}
        self._journal_entries: dict[str, Any] = {}
        self._charts: dict[str, Any] = {}
        self.audit = AuditTrail()

    # -- reconciliation runs -------------------------------------------
    def create_run(self, file_references: dict[str, list[str]]) -> str:
        """Create a run. The run id is content-derived: the same input file
        references produce the same run id, which keeps re-runs traceable."""
        parts = sorted((group, ref) for group, refs in sorted(file_references.items()) for ref in refs)
        run_id = stable_id("run", *parts)
        if run_id not in self._runs:
            self._runs[run_id] = {
                "run_id": run_id,
                "file_references": file_references,
                "created_at": _now(),
                "status": "created",
                "stages": {},
                "result": None,
                "report": None,
                "insights": None,
                "ingestion_report": None,
                "failed_stage": None,
                "failure_detail": None,
            }
            self.audit.record("run_created", run_id=run_id, file_references=file_references)
        return run_id

    def get_run(self, run_id: str) -> dict[str, Any]:
        if run_id not in self._runs:
            raise KeyError(f"unknown run: {run_id}")
        return self._runs[run_id]

    def record_stage(self, run_id: str, stage: str, output: Any) -> None:
        run = self.get_run(run_id)
        run["stages"][stage] = {"completed_at": _now()}
        self.audit.record("stage_completed", run_id=run_id, stage=stage)

    def fail_run(self, run_id: str, stage: str, detail: str) -> None:
        run = self.get_run(run_id)
        run["status"] = "failed"
        run["failed_stage"] = stage
        run["failure_detail"] = detail
        self.audit.record("run_failed", run_id=run_id, stage=stage, detail=detail)

    # -- journal entries -------------------------------------------------
    def put_journal_entry(self, entry: Any) -> None:
        self._journal_entries[entry.entry_id] = entry
        self.audit.record(
            "journal_entry_created", run_id=entry.run_id or None, entry_id=entry.entry_id, status=entry.status.value
        )

    def get_journal_entry(self, entry_id: str) -> Any:
        if entry_id not in self._journal_entries:
            raise KeyError(f"unknown journal entry: {entry_id}")
        return self._journal_entries[entry_id]

    def list_journal_entries(self, run_id: str | None = None) -> list[Any]:
        entries = list(self._journal_entries.values())
        if run_id is not None:
            entries = [e for e in entries if e.run_id == run_id]
        return entries

    # -- charts of accounts ----------------------------------------------
    def put_chart(self, chart_id: str, version: int, chart: dict[str, Any]) -> None:
        history = self._charts.setdefault(chart_id, {})
        history[version] = {"version": version, "stored_at": _now(), "chart": chart}
        self.audit.record("chart_version_stored", chart_id=chart_id, version=version)

    def get_chart(self, chart_id: str, version: int | None = None) -> dict[str, Any]:
        if chart_id not in self._charts:
            raise KeyError(f"unknown chart: {chart_id}")
        versions = self._charts[chart_id]
        if version is None:
            version = max(versions)
        if version not in versions:
            raise KeyError(f"unknown chart version: {chart_id} v{version}")
        return versions[version]

    def export_audit_json(self) -> str:
        return json.dumps(self.audit.query(), indent=2)
