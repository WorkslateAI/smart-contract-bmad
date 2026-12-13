"""Stories 10.6/10.7/10.8 — reporting, insights, and human review tests."""

import pytest

from recon_server.ingestion import ingest_file
from recon_server.insights import ADVISORY_LABEL, generate_insights
from recon_server.reconciliation import reconcile
from recon_server.reporting import generate_report
from recon_server.review import approve_entry, export_approved_entries, reject_entry, review_queue
from recon_server.standardization import standardize_dataset
from recon_server.storage import ArtifactStore


def _run(store, bank_b64, ledger_b64):
    bank_ds = ingest_file(store, "bank.csv", bank_b64, "bank")["dataset_id"]
    ledger_ds = ingest_file(store, "ledger.csv", ledger_b64, "ledger")["dataset_id"]
    standardize_dataset(store, bank_ds, "bank")
    standardize_dataset(store, ledger_ds, "ledger")
    return reconcile(store, bank_ds, ledger_ds)["run_id"]


def test_report_generation(bank_csv_b64, ledger_csv_b64):
    store = ArtifactStore()
    run_id = _run(store, bank_csv_b64, ledger_csv_b64)
    report = generate_report(store, run_id, beginning_balance=10000.0)
    assert report["balances"]["adjusted_bank_balance"] == round(10000.0 + 1500.0 - 950.0, 2)
    assert report["markdown"].startswith("# Bank Reconciliation Report")
    # FEE-01 unmatched bank debit -> proposed JE; all entries PROPOSED
    assert len(report["proposed_journal_entries"]) >= 1
    assert all(je["status"] == "proposed" for je in report["proposed_journal_entries"])
    # JEs reference their transactions and accounts
    je = report["proposed_journal_entries"][0]
    assert je["transaction_refs"]
    assert je["lines"][0]["account"]


def test_insights_are_advisory_and_non_mutating(bank_csv_b64, ledger_csv_b64):
    store = ArtifactStore()
    run_id = _run(store, bank_csv_b64, ledger_csv_b64)
    before = store.get_run(run_id)["result"]["summary"].copy()
    insights = generate_insights(store, run_id)
    assert insights["label"] == ADVISORY_LABEL
    assert insights["counts"]["high_severity"] >= 1  # duplicate detected
    # explanations cite transaction ids
    assert all(e["transaction_refs"] for e in insights["exception_explanations"])
    # reconciliation result unchanged
    assert store.get_run(run_id)["result"]["summary"] == before


def test_review_state_machine(bank_csv_b64, ledger_csv_b64):
    store = ArtifactStore()
    run_id = _run(store, bank_csv_b64, ledger_csv_b64)
    report = generate_report(store, run_id)
    entry_id = report["proposed_journal_entries"][0]["entry_id"]

    queue = review_queue(store)
    assert queue["pending_count"] == len(report["proposed_journal_entries"])

    approved = approve_entry(store, entry_id, reviewer="controller@corp.com", comment="verified")
    assert approved["status"] == "approved"
    assert approved["reviewer"] == "controller@corp.com"

    # decisions are final
    with pytest.raises(ValueError, match="final"):
        reject_entry(store, entry_id, "someone", "too late")
    with pytest.raises(ValueError, match="final"):
        approve_entry(store, entry_id, "someone")


def test_rejection_requires_reason(bank_csv_b64, ledger_csv_b64):
    store = ArtifactStore()
    run_id = _run(store, bank_csv_b64, ledger_csv_b64)
    report = generate_report(store, run_id)
    entry_id = report["proposed_journal_entries"][0]["entry_id"]
    with pytest.raises(ValueError, match="reason"):
        reject_entry(store, entry_id, "controller", "  ")


def test_export_only_approved(bank_csv_b64, ledger_csv_b64):
    store = ArtifactStore()
    run_id = _run(store, bank_csv_b64, ledger_csv_b64)
    report = generate_report(store, run_id)
    entries = report["proposed_journal_entries"]
    exported = export_approved_entries(store)
    assert exported["exported_count"] == 0  # nothing approved yet

    approve_entry(store, entries[0]["entry_id"], "controller")
    if len(entries) > 1:
        reject_entry(store, entries[1]["entry_id"], "controller", "incorrect account")
    exported = export_approved_entries(store)
    assert exported["exported_count"] == 1
    assert exported["entries"][0]["entry_id"] == entries[0]["entry_id"]
