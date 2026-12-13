"""Smoke check: verify the combined server on :8090 exposes both tool domains."""

import asyncio

from fastmcp import Client

RECON = {
    "ingest_file", "standardize_dataset", "load_chart_of_accounts", "categorize_dataset",
    "reconcile_datasets", "generate_report", "generate_insights", "get_review_queue",
    "approve_journal_entry", "reject_journal_entry", "export_approved_entries",
    "get_audit_trail", "health",
}


async def main() -> None:
    async with Client("http://127.0.0.1:8090/mcp") as client:
        tools = await client.list_tools()
        names = {t.name for t in tools}
        print(f"total tools: {len(names)}")
        recon_present = RECON & names
        print(f"reconciliation tools: {len(recon_present)}/13")
        missing = RECON - names
        if missing:
            print(f"MISSING recon tools: {sorted(missing)}")
        openapi = names - RECON
        print(f"openapi-generated tools: {sorted(openapi)}")
        assert len(recon_present) == 13, "not all reconciliation tools exposed"
        assert openapi, "no OpenAPI tools exposed"
        print("COMBINED SERVER OK")


if __name__ == "__main__":
    asyncio.run(main())
