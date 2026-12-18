"""Executes every payload in tests/fixtures/reconcile-tool-calls.json against
the real reconcile MCP tool and verifies responses — including the documented
expected_results summary values.

Placeholders like '<run_id from run response>' and '<entry_id je-...>' are
substituted with live values captured from the run responses.
"""

from __future__ import annotations

import json
from pathlib import Path
from typing import Any

import pytest
from fastmcp import Client

from recon_server.server import mcp

FIXTURE = Path(__file__).resolve().parents[1] / "fixtures" / "reconcile-tool-calls.json"


def load_spec() -> dict[str, Any]:
    return json.loads(FIXTURE.read_text(encoding="utf-8"))


def substitute(value: Any, context: dict[str, str]) -> Any:
    """Recursively replace placeholder strings with captured context values."""
    if isinstance(value, str):
        if value.startswith("<") and value.endswith(">"):
            if "run_id" in value:
                return context["run_id"]
            if "entry_id" in value:
                return context["entry_id"]
        return value
    if isinstance(value, list):
        return [substitute(v, context) for v in value]
    if isinstance(value, dict):
        return {k: substitute(v, context) for k, v in value.items()}
    return value


def find_call(spec: dict[str, Any], name: str) -> dict[str, Any]:
    for call in spec["calls"]:
        if call["name"] == name:
            return call
    raise KeyError(name)


async def call(client: Client, spec: dict[str, Any], name: str, context: dict[str, str]) -> dict[str, Any]:
    arguments = substitute(find_call(spec, name)["arguments"], context)
    return (await client.call_tool("reconcile", arguments)).data


@pytest.mark.asyncio
async def test_fixture_tool_calls_end_to_end():
    spec = load_spec()
    context: dict[str, str] = {}

    async with Client(mcp) as client:
        # ---- run_full_pipeline --------------------------------------------
        run = await call(client, spec, "run_full_pipeline", context)
        assert run["status"] == "pending_review", run
        assert run["run_id"]
        context["run_id"] = run["run_id"]

        expected = spec["expected_results"]["run_full_pipeline"]["summary"]
        for key, expected_value in expected.items():
            actual = run["summary"].get(key)
            assert actual == expected_value, f"summary.{key}: expected {expected_value!r}, got {actual!r}"

        entries = run["proposed_entries"]
        assert entries, "run must propose journal entries"
        assert all(e["status"] == "proposed" for e in entries)
        context["entry_id"] = entries[0]["entry_id"]

        # ---- run_with_options ----------------------------------------------
        run_opt = await call(client, spec, "run_with_options", context)
        assert run_opt["status"] == "pending_review", run_opt
        # same input files -> same content-derived run id
        assert run_opt["run_id"] == run["run_id"]

        # ---- review_run ------------------------------------------------------
        review = await call(client, spec, "review_run", context)
        assert review["run_id"] == context["run_id"]
        assert review["exceptions"]
        assert review["proposed_entries"]

        # ---- approve_entry ---------------------------------------------------
        approved = await call(client, spec, "approve_entry", context)
        assert approved["decided_count"] == 1, approved
        assert approved["decided"][0]["status"] == "approved"
        assert approved["decided"][0]["reviewer"] == "jane.cfo@example.com"

        # ---- reject_entry (second pending entry) ------------------------------
        remaining = [e["entry_id"] for e in entries if e["entry_id"] != context["entry_id"]]
        if remaining:
            reject_context = {**context, "entry_id": remaining[0]}
            rejected = await call(client, spec, "reject_entry", reject_context)
            assert rejected["decided_count"] == 1, rejected
            assert rejected["decided"][0]["status"] == "rejected"

        # ---- negative: missing invoices group ---------------------------------
        needs_input = await call(client, spec, "negative_missing_group", context)
        assert needs_input["status"] == "needs_input", needs_input
        assert "invoices" in needs_input["missing"]

        # ---- negative: approve without reviewer --------------------------------
        denied = await call(client, spec, "negative_approve_without_reviewer", context)
        assert denied.get("error") is True, denied
        # decisions are final at this point, but the missing reviewer must be
        # reported regardless — either as invalid_input or the human-gate error
        assert "reviewer" in denied["message"]
