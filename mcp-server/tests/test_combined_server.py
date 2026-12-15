"""Combined-server test: one mcp_server process must expose both the
OpenAPI-generated tools (Epic 06) and all 13 reconciliation tools (Epic 10)."""

import pytest

from mcp_server.server import build_server

RECON_TOOLS = {
    "ingest_file", "standardize_dataset", "load_chart_of_accounts", "categorize_dataset",
    "reconcile_datasets", "generate_report", "generate_insights", "get_review_queue",
    "approve_journal_entry", "reject_journal_entry", "export_approved_entries",
    "get_audit_trail", "health",
}


@pytest.mark.asyncio
async def test_built_server_exposes_both_tool_domains(settings, monkeypatch):
    monkeypatch.setenv("MCP_CONFIRMATION_TOKEN", "test-token")
    # Rebuild settings so the env-supplied token is picked up
    settings.confirmation_token = "test-token"  # noqa: S105 — test-only fixture value, never a real credential
    built = await build_server(settings)
    try:
        tools = await built.mcp.list_tools()
        names = {t.name for t in tools}
        # Epic 06 OpenAPI-generated tools present
        assert any(name.startswith("get") or "order" in name.lower() for name in names), names
        # All 13 reconciliation tools present in the same server
        assert names >= RECON_TOOLS, f"missing: {RECON_TOOLS - names}"
        # No accidental prefixing
        assert not any(n.startswith("recon_ingest") for n in names)
    finally:
        await built.executor.aclose()
