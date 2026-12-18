"""End-to-end exercise of the reconcile MCP tool using tests/fixtures data.

Runs the full workflow through the MCP protocol (in-process client):
  run -> review -> approve/reject (human-gated decisions).

Usage:  .venv/Scripts/python test_reconcile_fixtures.py
"""

from __future__ import annotations

import asyncio
import json
from pathlib import Path

from fastmcp import Client

from recon_server.server import mcp

FIXTURES = Path(__file__).parent / "fixtures"

SOURCE_FILES = {
    "invoices": [str(FIXTURES / "invoices-jan.csv")],
    "bank_statements": [str(FIXTURES / "bank-statement-jan.csv")],
    "ledger_transactions": [str(FIXTURES / "ledger-jan.csv")],
}


def show(title: str, data) -> None:
    print(f"\n=== {title} ===")
    print(json.dumps(data, indent=2, default=str)[:3000])


async def main() -> None:
    async with Client(mcp) as client:
        tools = await client.list_tools()
        print(f"tools exposed: {[t.name for t in tools]}")
        assert {t.name for t in tools} == {"reconcile"}

        # 1. run — executes stages 1-5 in one invocation
        run = (
            await client.call_tool(
                "reconcile",
                {"action": "run", **SOURCE_FILES},
            )
        ).data
        show("run", {k: v for k, v in run.items() if k in ("status", "run_id", "summary", "message")})
        assert run["status"] == "pending_review", run
        run_id = run["run_id"]

        print("\ningestion report:")
        for group, info in run["ingestion_report"]["groups"].items():
            print(f"  {group}: valid={info['valid_records']} rejected={info['rejected_records']}")

        print(f"\nsummary: {json.dumps(run['summary'], default=str)}")
        print(f"proposed entries: {len(run['proposed_entries'])}")
        for e in run["proposed_entries"]:
            print(f"  {e['entry_id']}: {e.get('description', e.get('memo', ''))!r} status={e['status']}")

        # 2. review — read-only inspection
        review = (await client.call_tool("reconcile", {"action": "review", "run_id": run_id})).data
        excs = review["exceptions"]
        print(f"\nreview: status={review['status']} exception groups={len(excs)}")
        if isinstance(excs, dict):
            for kind, items in excs.items():
                print(f"  {kind}: {len(items)} item(s)")
                for item in (items[:2] if isinstance(items, list) else []):
                    print(f"    {json.dumps(item, default=str)[:200]}")
        else:
            for exc in excs[:5]:
                print(f"  exception: {json.dumps(exc, default=str)[:200]}")

        # 3. approve/reject must name a human reviewer
        entries = [e["entry_id"] for e in run["proposed_entries"]]
        if entries:
            denied = (
                await client.call_tool(
                    "reconcile",
                    {"action": "approve", "run_id": run_id, "decisions": [{"entry_id": entries[0]}]},
                )
            ).data
            assert denied.get("error") is True
            print(f"\napprove without reviewer correctly denied: {denied['message'][:120]}")

            approved = (
                await client.call_tool(
                    "reconcile",
                    {
                        "action": "approve",
                        "run_id": run_id,
                        "reviewer": "demo.human@example.com",
                        "decisions": [{"entry_id": entries[0], "comment": "verified against bank statement"}],
                    },
                )
            ).data
            print(
                f"approved: decided={approved['decided_count']} "
                f"pending={approved['pending_count']} status={approved['status']}"
            )

            if len(entries) > 1:
                rejected = (
                    await client.call_tool(
                        "reconcile",
                        {
                            "action": "reject",
                            "run_id": run_id,
                            "reviewer": "demo.human@example.com",
                            "decisions": [{"entry_id": entries[1], "reason": "needs investigation"}],
                        },
                    )
                ).data
                print(f"rejected: decided={rejected['decided_count']} status={rejected['decided'][0]['status']}")

        print("\nALL CHECKS PASSED")


if __name__ == "__main__":
    asyncio.run(main())
