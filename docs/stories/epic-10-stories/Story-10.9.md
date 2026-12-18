# Story 10.9 — Expose Single reconcile Tool with One-Shot Five-Stage Orchestration

**Story Points:** 8 (revised from 5, 2026-12-16 — single-tool surface plus one-shot orchestration and halting rules)
**Status:** Revised — new acceptance criteria (marked †) are not yet evidence-verified; original scope was Done 2026-12-15. NOTE: the original multi-tool design is superseded — MCP clients now see exactly one tool.

As a platform engineer,
I want the entire workflow exposed through one MCP tool that runs all stages in a single invocation,
so that Claude's only interventions are supplying inputs and collecting human review decisions.

## Acceptance Criteria

- The MCP server lists exactly one tool, `reconcile`; stages, parsers, and skills are internal and never exposed as tools. Any other tools are removed from the server listing. †
- `reconcile` accepts an `action` parameter: `run` (default), `review`, `approve`, `reject` — with typed input/output schemas per action. †
- `action: run` accepts three source groups (invoices, bank_statements, ledger_transactions — multiple file references each) plus optional chart_of_accounts, and executes Stages 1–5 in one invocation without pausing. †
- A run call with a missing or empty source group returns `needs_input` listing what is missing, and no stage executes. †
- A completed run returns `pending_review` carrying the run ID, ingestion report, reconciliation results, reports, insights, and proposed entries awaiting review. †
- Halting rules per epic section 8: a source group with no valid records after Stage 1 halts the run with `failed`, naming the group; individually rejected records do not halt the run. †
- A failure in any stage stops the run at that stage, returns `failed` naming the stage plus the outputs of completed stages; later stages never run on incomplete data. †
- Each run records run ID, file references, extraction metadata, per-stage processing history, and every review decision with timestamps. †
- Stages 1–4 are deterministic — reproducible from the same inputs and configuration; only Stage 5 AI-generated text may vary. †
- Error responses are structured so the MCP client can explain failures to the user.
- Tool description is written so Claude correctly uses run → review → approve/reject sequencing and never approves autonomously. †
- End-to-end integration test executes the full workflow through the MCP protocol with fixture data, including needs_input, pending_review, and failed paths. †
- Tool inventory and usage are documented.

## Dependencies

- Stories 10.2 through 10.8.

## References

- Epic — [Intelligent Accounting Reconciliation MCP Platform](../../epics/epic-10-reconciliation.md), Objectives 10–11
