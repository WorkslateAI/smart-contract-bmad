"""Story 10.5 — deterministic reconciliation tests."""

from recon_server.ingestion import ingest_file
from recon_server.reconciliation import reconcile
from recon_server.standardization import standardize_dataset
from recon_server.storage import ArtifactStore


def _prep(store, bank_b64, ledger_b64):
    bank_ds = ingest_file(store, "bank.csv", bank_b64, "bank")["dataset_id"]
    ledger_ds = ingest_file(store, "ledger.csv", ledger_b64, "ledger")["dataset_id"]
    standardize_dataset(store, bank_ds, "bank")
    standardize_dataset(store, ledger_ds, "ledger")
    return bank_ds, ledger_ds


def test_full_reconciliation(bank_csv_b64, ledger_csv_b64):
    store = ArtifactStore()
    bank_ds, ledger_ds = _prep(store, bank_csv_b64, ledger_csv_b64)
    result = reconcile(store, bank_ds, ledger_ds)

    s = result["summary"]
    # DEP-001 exact, WIRE-200 exact ref (different dates -> timing diff), CHK-1001 exact ref,
    # CHK-1002 exact ref; duplicates collapse one DEP-002 pair
    assert s["matched_count"] == 4
    # second DEP-002 in the bank file is a duplicate
    assert s["duplicate_count"] == 1
    # FEE-01 (bank only), one DEP-002 (bank only after dup removal)
    assert s["unmatched_bank_count"] == 2
    # CHK-1003 (ledger only)
    assert s["unmatched_ledger_count"] == 1
    # timing difference: WIRE-200 posted 01/07 bank vs 01/06 ledger
    assert s["timing_difference_count"] == 1
    # outstanding check: ledger debit CHK-1003 not cleared
    assert s["outstanding_checks_total"] == 950.0
    # every match records its basis
    assert all(m["match_basis"] for m in result["matched"])


def test_determinism_identical_inputs(bank_csv_b64, ledger_csv_b64):
    store = ArtifactStore()
    bank_ds, ledger_ds = _prep(store, bank_csv_b64, ledger_csv_b64)
    r1 = reconcile(store, bank_ds, ledger_ds)
    r2 = reconcile(store, bank_ds, ledger_ds)
    for key in ("matched", "unmatched_bank", "unmatched_ledger", "duplicates", "summary"):
        assert r1[key] == r2[key]


def test_tolerance_matching():
    import base64

    bank = b"Date,Description,Reference,Amount\n2024-01-10,Payment,P-1,-100.00\n"
    ledger = b"Posted Date,Memo,Ref,Debit,Credit\n01/12/2024,Payment,P-9,100.00,\n"
    store = ArtifactStore()
    bank_ds, ledger_ds = _prep(store, base64.b64encode(bank).decode(), base64.b64encode(ledger).decode())
    result = reconcile(store, bank_ds, ledger_ds, date_tolerance_days=3)
    assert result["summary"]["matched_count"] == 1
    assert result["matched"][0]["match_phase"] == "tolerance"
    assert result["matched"][0]["timing_difference"] is True


def test_duplicates_not_matched_twice():
    import base64

    bank = b"Date,Description,Reference,Amount\n2024-01-05,Pay,X-1,-50.00\n2024-01-05,Pay,X-1,-50.00\n"
    ledger = b"Posted Date,Memo,Ref,Debit,Credit\n01/05/2024,Pay,X-1,50.00,\n"
    store = ArtifactStore()
    bank_ds, ledger_ds = _prep(store, base64.b64encode(bank).decode(), base64.b64encode(ledger).decode())
    result = reconcile(store, bank_ds, ledger_ds)
    # one bank copy is a duplicate; the other matches the single ledger entry exactly once
    assert result["summary"]["duplicate_count"] == 1
    assert result["summary"]["matched_count"] == 1
