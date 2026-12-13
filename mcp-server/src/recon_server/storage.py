"""In-memory artifact store with immutable audit trail.

Datasets, pipeline artifacts, reconciliation runs, journal entries and
audit records are addressable by stable identifiers so MCP clients can
chain tool calls across the five-stage workflow.
"""

from __future__ import annotations

import json
import threading
import uuid
from dataclasses import dataclass, field
from datetime import UTC, datetime
from typing import Any

MAX_UPLOAD_BYTES = 20 * 1024 * 1024  # 20 MB upload guard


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

    def record(self, event: str, actor: str = "system", **details: Any) -> None:
        with self._lock:
            self._seq += 1
            self._records.append(
                AuditRecord(seq=self._seq, timestamp=_now(), event=event, actor=actor, details=details)
            )

    def query(self, event: str | None = None) -> list[dict[str, Any]]:
        with self._lock:
            records = list(self._records)
        if event:
            records = [r for r in records if r.event == event]
        return [
            {"seq": r.seq, "timestamp": r.timestamp, "event": r.event, "actor": r.actor, "details": r.details}
            for r in records
        ]


class ArtifactStore:
    """Stores pipeline artifacts keyed by dataset/run identifiers."""

    def __init__(self) -> None:
        self._datasets: dict[str, dict[str, Any]] = {}
        self._runs: dict[str, dict[str, Any]] = {}
        self._journal_entries: dict[str, Any] = {}
        self._charts: dict[str, Any] = {}
        self.audit = AuditTrail()

    # -- datasets ------------------------------------------------------
    def create_dataset(self, kind: str, metadata: dict[str, Any]) -> str:
        dataset_id = f"ds-{uuid.uuid4().hex[:12]}"
        self._datasets[dataset_id] = {
            "dataset_id": dataset_id,
            "kind": kind,
            "created_at": _now(),
            "metadata": metadata,
            "artifacts": {},
        }
        self.audit.record("dataset_created", dataset_id=dataset_id, kind=kind)
        return dataset_id

    def put_artifact(self, dataset_id: str, stage: str, artifact: Any) -> None:
        if dataset_id not in self._datasets:
            raise KeyError(f"unknown dataset: {dataset_id}")
        self._datasets[dataset_id]["artifacts"][stage] = artifact
        self.audit.record("artifact_stored", dataset_id=dataset_id, stage=stage)

    def get_dataset(self, dataset_id: str) -> dict[str, Any]:
        if dataset_id not in self._datasets:
            raise KeyError(f"unknown dataset: {dataset_id}")
        return self._datasets[dataset_id]

    # -- reconciliation runs -------------------------------------------
    def create_run(self, bank_dataset: str, ledger_dataset: str) -> str:
        run_id = f"run-{uuid.uuid4().hex[:12]}"
        self._runs[run_id] = {
            "run_id": run_id,
            "bank_dataset": bank_dataset,
            "ledger_dataset": ledger_dataset,
            "created_at": _now(),
            "result": None,
        }
        self.audit.record("run_created", run_id=run_id)
        return run_id

    def put_run_result(self, run_id: str, result: dict[str, Any]) -> None:
        if run_id not in self._runs:
            raise KeyError(f"unknown run: {run_id}")
        self._runs[run_id]["result"] = result
        self.audit.record("run_completed", run_id=run_id)

    def get_run(self, run_id: str) -> dict[str, Any]:
        if run_id not in self._runs:
            raise KeyError(f"unknown run: {run_id}")
        return self._runs[run_id]

    # -- journal entries -------------------------------------------------
    def put_journal_entry(self, entry: Any) -> None:
        self._journal_entries[entry.entry_id] = entry
        self.audit.record("journal_entry_created", entry_id=entry.entry_id, status=entry.status.value)

    def get_journal_entry(self, entry_id: str) -> Any:
        if entry_id not in self._journal_entries:
            raise KeyError(f"unknown journal entry: {entry_id}")
        return self._journal_entries[entry_id]

    def list_journal_entries(self) -> list[Any]:
        return list(self._journal_entries.values())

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
