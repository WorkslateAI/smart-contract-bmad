"""Story 10.9 — end-to-end test of the full five-stage workflow through the MCP protocol."""

import pytest
from fastmcp import Client

from recon_server.server import mcp


@pytest.mark.asyncio
async def test_full_workflow_over_mcp(bank_csv_b64, ledger_csv_b64, chart):
    async with Client(mcp) as client:
        # health
        tools = await client.list_tools()
        tool_names = {t.name for t in tools}
        for expected in (
            "ingest_file", "standardize_dataset", "load_chart_of_accounts", "categorize_dataset",
            "reconcile_datasets", "generate_report", "generate_insights", "get_review_queue",
            "approve_journal_entry", "reject_journal_entry", "export_approved_entries",
            "get_audit_trail", "health",
        ):
            assert expected in tool_names

        def unwrap(r):
            return r.data

        # Stage 1 — ingest both files
        bank = unwrap(await client.call_tool(
            "ingest_file", {"filename": "bank.csv", "content_base64": bank_csv_b64, "kind": "bank"}))
        ledger = unwrap(await client.call_tool(
            "ingest_file", {"filename": "ledger.csv", "content_base64": ledger_csv_b64, "kind": "ledger"}))
        assert not bank.get("error") and not ledger.get("error")

        # Stage 2 — standardize
        sb = unwrap(await client.call_tool(
            "standardize_dataset", {"dataset_id": bank["dataset_id"], "source": "bank"}))
        sl = unwrap(await client.call_tool(
            "standardize_dataset", {"dataset_id": ledger["dataset_id"], "source": "ledger"}))
        assert sb["quarantined_count"] == 0 and sl["quarantined_count"] == 0

        # Stage 3 — chart + categorize
        loaded = unwrap(await client.call_tool(
            "load_chart_of_accounts", {"chart_id": "coa", "version": 1, "chart": chart}))
        assert loaded["account_count"] == 4
        cb = unwrap(await client.call_tool(
            "categorize_dataset", {"dataset_id": bank["dataset_id"], "chart_id": "coa"}))
        assert cb["categorized"] > 0

        # Stage 4 — reconcile
        recon = unwrap(await client.call_tool(
            "reconcile_datasets",
            {"bank_dataset_id": bank["dataset_id"], "ledger_dataset_id": ledger["dataset_id"]}))
        assert recon["summary"]["matched_count"] == 4
        run_id = recon["run_id"]

        # Stage 5 — report
        report = unwrap(await client.call_tool(
            "generate_report", {"run_id": run_id, "beginning_balance": 10000.0}))
        assert report["proposed_journal_entries"]

        # Insights — advisory
        ins = unwrap(await client.call_tool("generate_insights", {"run_id": run_id}))
        assert "ADVISORY" in ins["label"]

        # Human review — approve first entry, export
        queue = unwrap(await client.call_tool("get_review_queue", {}))
        assert queue["pending_count"] == len(report["proposed_journal_entries"])
        first = queue["pending"][0]["entry_id"]
        appr = unwrap(await client.call_tool(
            "approve_journal_entry", {"entry_id": first, "reviewer": "cfo@corp.com", "comment": "ok"}))
        assert appr["status"] == "approved"
        exported = unwrap(await client.call_tool("export_approved_entries", {}))
        assert exported["exported_count"] == 1

        # Audit trail covers the whole pipeline
        audit = unwrap(await client.call_tool("get_audit_trail", {}))
        events = {r["event"] for r in audit["records"]}
        assert "dataset_created" in events
        assert "categorization_completed" in events
        assert "run_completed" in events
        assert "journal_entry_approved" in events


@pytest.mark.asyncio
async def test_structured_error_response():
    async with Client(mcp) as client:
        result = (await client.call_tool(
            "ingest_file", {"filename": "x.exe", "content_base64": "eA==", "kind": "bank"})).data
        assert result["error"] is True
        assert result["type"]
        assert result["message"]
        bad = (await client.call_tool(
            "standardize_dataset", {"dataset_id": "ds-nope", "source": "bank"})).data
        assert bad["error"] is True
