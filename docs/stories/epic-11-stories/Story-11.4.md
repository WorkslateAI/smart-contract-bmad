# Story 11.4 — MCP Java Client Integration, Tool Discovery, and Invocation Contracts

**Story Points:** 5
**Status:** Ready

As a reconciliation platform engineer,
I want a Java MCP client that discovers and invokes the internal MCP server's reconciliation tools with typed contracts,
so that all worker activities share one reliable integration layer into `http://localhost:8090/mcp`.

## Acceptance Criteria

- `McpClient`, `McpToolRegistry`, and `McpToolInvoker` components are implemented per the epic package structure using the MCP Java client.
- The client connects to the internal MCP server endpoint `http://localhost:8090/mcp` using externalized connection and request timeout configuration.
- Tool discovery enumerates the available internal reconciliation tools at runtime; discovery results and selected invocation metadata are captured for auditability.
- Each of the twelve reconciliation activities (bank/ledger/invoice extraction, normalization, counterparty identification, matching, amount validation, date validation, duplicate detection, missing identification, discrepancy classification, evidence generation) has a defined, versioned input/output contract mapped to its corresponding internal MCP tool.
- Tool invocation validates MCP responses before mapping them into process variables; malformed or error responses raise `McpInvocationException` with documented mapping to job failure vs. BPMN error.
- MCP connection failures are handled distinctly from tool-level business errors — never silently swallowed.
- If the MCP server or a specific tool is unavailable in a given environment, the adapter is still implemented and the missing runtime dependency is clearly documented — successful external operations are never simulated.
- Integration tests cover tool discovery, typed invocation, response validation, timeout behavior, and connection-failure handling against a real or Testcontainers-hosted MCP server.

## Dependencies

- Story 11.1 — architecture blueprint and variable schema.
- Story 11.2 — worker application scaffolding and MCP configuration.

## References

- Epic — [Implement and Deploy AI-Powered Financial Reconciliation Workflow](../../epics/epic-11-workflow.md), Section 3 Step 3 (MCP-Driven Ad-Hoc Reconciliation Subprocess), Section 5 (MCP Configuration), and Section 9 (BMAD Execution Instructions — no simulated integrations)
