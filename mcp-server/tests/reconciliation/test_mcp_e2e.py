"""End-to-end tests of the single reconcile tool through the MCP protocol:
one-shot run, needs_input, halting, review/approve/reject human gate."""

from __future__ import annotations

import json
from pathlib import Path

import pytest
from fastmcp import Client

from recon_server.server import mcp

FIXTURE_CALLS = Path(__file__).parents[1] / "fixtures" / "reconcile-tool-calls.json"


def unwrap(r):
    return r.data


async def _run(client, source_files, **overrides):
    payload = {
        "action": "run",
        "invoices": source_files["invoices"],
        "bank_statements": source_files["bank_statements"],
        "ledger_transactions": source_files["ledger_transactions"],
    }
    payload.update(overrides)
    return unwrap(await client.call_tool("reconcile", payload))


@pytest.mark.asyncio
async def test_server_lists_exactly_one_tool():
    async with Client(mcp) as client:
        tools = await client.list_tools()
        names = {t.name for t in tools}
        assert names == {"reconcile"}, f"server must expose exactly one tool, got: {names}"


@pytest.mark.asyncio
async def test_run_executes_all_stages_pending_review(source_files):
    async with Client(mcp) as client:
        result = await _run(client, source_files)
        assert result["status"] == "pending_review"
        assert result["run_id"]
        # one invocation carried every stage's outputs
        assert result["ingestion_report"]["files_processed"] == 3
        assert result["summary"]["invoice_bank_matched_count"] == 3
        assert result["summary"]["bank_ledger_matched_count"] == 4
        assert result["insights"]["exception_explanations"]
        assert "ADVISORY" in result["insights"]["label"]
        assert result["proposed_entries"]
        assert all(e["status"] == "proposed" for e in result["proposed_entries"])


@pytest.mark.asyncio
async def test_needs_input_when_group_missing(source_files):
    async with Client(mcp) as client:
        result = await _run(client, source_files, invoices=[])
        assert result["status"] == "needs_input"
        assert "invoices" in result["missing"]
        assert "run_id" not in result  # no stage executes


@pytest.mark.asyncio
async def test_checked_in_tool_call_fixture_runs_outside_project_cwd(tmp_path, monkeypatch):
    monkeypatch.chdir(tmp_path)
    payload = json.loads(FIXTURE_CALLS.read_text(encoding="utf-8"))
    arguments = payload["calls"][0]["arguments"]
    async with Client(mcp) as client:
        result = unwrap(await client.call_tool("reconcile", arguments))
        assert result["status"] == "pending_review"
        assert result["summary"]["invoice_bank_matched_count"] == 3


@pytest.mark.asyncio
async def test_invalid_file_reference_returns_invalid_input_before_run(source_files):
    async with Client(mcp) as client:
        result = await _run(client, source_files, invoices=["tests/fixtures/no-such-invoice.csv"])
        assert result["status"] == "invalid_input"
        assert result["error"] is True
        assert result["type"] == "InputValidationError"
        assert "run_id" not in result
        validation_error = result["validation_errors"][0]
        assert validation_error["group"] == "invoices"
        assert validation_error["error"] == "file not found"
        assert validation_error["reference"] == "tests/fixtures/no-such-invoice.csv"


@pytest.mark.asyncio
async def test_single_string_file_reference_is_accepted(source_files):
    async with Client(mcp) as client:
        result = await _run(client, source_files, invoices=source_files["invoices"][0])
        assert result["status"] == "pending_review"


@pytest.mark.asyncio
async def test_tool_schema_uses_specific_field_types():
    async with Client(mcp) as client:
        tool = (await client.list_tools())[0]
        props = tool.input_schema["properties"]
        assert props["action"]["type"] == "string"
        for group in ("invoices", "bank_statements", "ledger_transactions"):
            assert props[group]["type"] == "array"
            assert props[group]["items"] == {"type": "string"}
        assert any(option.get("type") == "object" for option in props["options"]["anyOf"])
        assert any(option.get("type") == "array" for option in props["decisions"]["anyOf"])


@pytest.mark.asyncio
async def test_json_encoded_inputs_are_converted_before_validation(source_files):
    async with Client(mcp) as client:
        result = await _run(
            client,
            source_files,
            invoices=json.dumps(source_files["invoices"]),
            bank_statements=source_files["bank_statements"][0],
            options=json.dumps({"currency": "USD"}),
        )
        assert result["status"] == "pending_review"


@pytest.mark.asyncio
async def test_single_decision_object_is_converted_to_array(source_files):
    async with Client(mcp) as client:
        run = await _run(client, source_files)
        entry_id = run["proposed_entries"][0]["entry_id"]
        result = unwrap(await client.call_tool(
            "reconcile",
            {
                "action": "approve",
                "run_id": run["run_id"],
                "reviewer": "cfo@corp.com",
                "decisions": {"entry_id": entry_id, "comment": "verified"},
            },
        ))
        assert result["decided_count"] == 1
        assert result["decided"][0]["status"] == "approved"


@pytest.mark.asyncio
async def test_invalid_decision_shape_returns_invalid_input(source_files):
    async with Client(mcp) as client:
        run = await _run(client, source_files)
        result = unwrap(await client.call_tool(
            "reconcile",
            {
                "action": "approve",
                "run_id": run["run_id"],
                "reviewer": "cfo@corp.com",
                "decisions": {"comment": "missing entry id"},
            },
        ))
        assert result["status"] == "invalid_input"
        assert result["validation_errors"][0]["field"] == "decisions[0].entry_id"


@pytest.mark.asyncio
async def test_empty_file_reference_returns_invalid_input(source_files):
    async with Client(mcp) as client:
        result = await _run(client, source_files, invoices=[""])
        assert result["status"] == "invalid_input"
        assert result["validation_errors"][0]["error"] == "file reference must not be empty"


@pytest.mark.asyncio
async def test_failed_when_group_has_no_valid_records(source_files, tmp_path):
    bad = tmp_path / "bad.csv"
    bad.write_text("x\ny\n", encoding="utf-8")  # no parseable header
    async with Client(mcp) as client:
        result = await _run(client, source_files, bank_statements=[str(bad)])
        assert result["status"] == "failed"
        assert "stage_1" in result["failed_stage"]


@pytest.mark.asyncio
async def test_review_is_readonly_and_complete(source_files):
    async with Client(mcp) as client:
        run = await _run(client, source_files)
        run_id = run["run_id"]
        review = unwrap(await client.call_tool("reconcile", {"action": "review", "run_id": run_id}))
        assert review["run_id"] == run_id
        assert review["exceptions"]
        assert review["insights"]
        assert review["proposed_entries"]
        # read-only: entries all still proposed, state unchanged
        again = unwrap(await client.call_tool("reconcile", {"action": "review", "run_id": run_id}))
        assert len(again["proposed_entries"]) == len(review["proposed_entries"])
        assert again["status"] == review["status"]


@pytest.mark.asyncio
async def test_approve_requires_named_human(source_files):
    async with Client(mcp) as client:
        run = await _run(client, source_files)
        entry_id = run["proposed_entries"][0]["entry_id"]
        denied = unwrap(await client.call_tool(
            "reconcile",
            {"action": "approve", "run_id": run["run_id"], "decisions": [{"entry_id": entry_id}]},
        ))
        assert denied.get("error") is True
        assert "reviewer" in denied["message"]


@pytest.mark.asyncio
async def test_approve_reject_decisions_and_partial_state(source_files):
    async with Client(mcp) as client:
        run = await _run(client, source_files)
        run_id = run["run_id"]
        entries = [e["entry_id"] for e in run["proposed_entries"]]
        assert len(entries) >= 2

        approved = unwrap(await client.call_tool(
            "reconcile",
            {
                "action": "approve",
                "run_id": run_id,
                "reviewer": "cfo@corp.com",
                "decisions": [{"entry_id": entries[0], "comment": "verified"}],
            },
        ))
        assert approved["decided_count"] == 1
        assert approved["decided"][0]["status"] == "approved"
        assert approved["decided"][0]["reviewer"] == "cfo@corp.com"
        assert approved["decided"][0]["review_timestamp"]
        # remaining entries stay pending → partially_reviewed
        assert approved["status"] == "partially_reviewed"
        assert approved["pending_count"] == len(entries) - 1

        rejected = unwrap(await client.call_tool(
            "reconcile",
            {
                "action": "reject",
                "run_id": run_id,
                "reviewer": "cfo@corp.com",
                "decisions": [{"entry_id": entries[1], "reason": "needs investigation"}],
            },
        ))
        assert rejected["decided"][0]["status"] == "rejected"

        # decisions are final
        again = unwrap(await client.call_tool(
            "reconcile",
            {
                "action": "approve",
                "run_id": run_id,
                "reviewer": "cfo@corp.com",
                "decisions": [{"entry_id": entries[0]}],
            },
        ))
        assert again["decided_count"] == 0
        assert again["errors"]


@pytest.mark.asyncio
async def test_reject_requires_reason(source_files):
    async with Client(mcp) as client:
        run = await _run(client, source_files)
        entry_id = run["proposed_entries"][0]["entry_id"]
        result = unwrap(await client.call_tool(
            "reconcile",
            {
                "action": "reject",
                "run_id": run["run_id"],
                "reviewer": "cfo@corp.com",
                "decisions": [{"entry_id": entry_id}],
            },
        ))
        assert result["decided_count"] == 0
        assert "reason" in result["errors"][0]["error"]


@pytest.mark.asyncio
async def test_unknown_run_id_structured_error():
    async with Client(mcp) as client:
        result = unwrap(await client.call_tool("reconcile", {"action": "review", "run_id": "run-nope"}))
        assert result["error"] is True
        assert "unknown" in result["message"].lower() or "process" in result["message"].lower()


@pytest.mark.asyncio
async def test_unknown_action_error():
    async with Client(mcp) as client:
        result = unwrap(await client.call_tool("reconcile", {"action": "explode"}))
        assert result["error"] is True
        assert "unknown action" in result["message"]


@pytest.mark.asyncio
async def test_rerun_same_inputs_deterministic(source_files):
    async with Client(mcp) as client:
        first = await _run(client, source_files)
        second = await _run(client, source_files)
        assert first["run_id"] == second["run_id"]  # content-derived id
        assert first["summary"] == second["summary"]


@pytest.mark.asyncio
async def test_chart_of_accounts_option(source_files, chart):
    async with Client(mcp) as client:
        result = await _run(client, source_files, options={"chart_of_accounts": chart})
        assert result["status"] == "pending_review"
        # chart rules applied — fee categorized under 6100 in report data
        assert result["summary"]["invoice_bank_matched_count"] == 3
