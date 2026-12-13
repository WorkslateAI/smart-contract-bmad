"""Story 10.4 — categorization tests."""

import pytest

from recon_server.categorization import categorize_dataset, load_chart, validate_chart
from recon_server.ingestion import ingest_file
from recon_server.standardization import standardize_dataset
from recon_server.storage import ArtifactStore


def _prep(store, b64, kind):
    ds = ingest_file(store, "f.csv", b64, kind)["dataset_id"]
    standardize_dataset(store, ds, kind)
    return ds


def test_chart_validation_rejects_bad_charts():
    assert validate_chart({})
    assert validate_chart({"accounts": []})
    assert validate_chart({"accounts": [{"code": "1"}, ]})  # missing name
    assert validate_chart({"accounts": [{"code": "1", "name": "x", "rules": [{"pattern": "["}]}]})
    assert not validate_chart({"accounts": [{"code": "1", "name": "x", "rules": [{"contains": "a"}]}]})


def test_categorization_matches_rules(bank_csv_b64, chart):
    store = ArtifactStore()
    load_chart(store, "coa", 1, chart)
    ds = _prep(store, bank_csv_b64, "bank")
    result = categorize_dataset(store, ds, "coa")
    assert result["categorized"] > 0
    artifact = store.get_dataset(ds)["artifacts"]["categorized"]
    fee = next(t for t in artifact["transactions"] if t["reference"] == "FEE-01")
    assert fee["category"] == "6100"
    assert "Bank Fees" in fee["category_basis"]
    chk = next(t for t in artifact["transactions"] if t["reference"] == "CHK-1001")
    assert chk["category"] == "5000"  # reference_prefix rule


def test_uncategorized_flagged_as_exceptions(chart):
    import base64

    content = b"Date,Description,Amount\n2024-01-01,Mystery transaction zzq,42.00\n"
    store = ArtifactStore()
    load_chart(store, "coa", 1, chart)
    ds = _prep(store, base64.b64encode(content).decode(), "bank")
    result = categorize_dataset(store, ds, "coa")
    assert result["uncategorized_count"] == 1
    assert result["uncategorized"][0]["description"] == "Mystery transaction zzq"


def test_deterministic_first_account_wins(bank_csv_b64):
    chart = {
        "accounts": [
            {"code": "AAAA", "name": "First", "rules": [{"contains": "deposit"}]},
            {"code": "BBBB", "name": "Second", "rules": [{"contains": "deposit"}]},
        ]
    }
    store = ArtifactStore()
    load_chart(store, "coa", 1, chart)
    ds = _prep(store, bank_csv_b64, "bank")
    categorize_dataset(store, ds, "coa")
    artifact = store.get_dataset(ds)["artifacts"]["categorized"]
    dep = next(t for t in artifact["transactions"] if t["reference"] == "DEP-001")
    assert dep["category"] == "AAAA"  # chart order is deterministic


def test_chart_versioning(chart):
    store = ArtifactStore()
    load_chart(store, "coa", 1, chart)
    chart_v2 = {"accounts": chart["accounts"] + [{"code": "7000", "name": "Other", "rules": [{"contains": "x"}]}]}
    load_chart(store, "coa", 2, chart_v2)
    assert len(store.get_chart("coa")["chart"]["accounts"]) == 5  # latest
    assert len(store.get_chart("coa", 1)["chart"]["accounts"]) == 4  # versioned history
    with pytest.raises(KeyError):
        store.get_chart("coa", 99)
