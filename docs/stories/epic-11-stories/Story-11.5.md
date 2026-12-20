# Story 11.5 — AWS Bedrock AI Workers and Controlled Iteration Loop

**Story Points:** 8
**Status:** Ready

As a reconciliation platform engineer,
I want the `reconciliation.ai.analyze` and `reconciliation.ai.evaluate` Java workers backed by AWS Bedrock, wired into an explicit BPMN iteration loop,
so that AI-driven analysis and re-evaluation improve reconciliation quality while execution is guaranteed to terminate within bounded iterations.

## Acceptance Criteria

- `InitialAnalysisWorker` implements job type `reconciliation.ai.analyze`: connects to AWS Bedrock via the AWS SDK, reads document references from process variables, analyzes document structures, identifies transaction attributes, generates the initial reconciliation context, and stores structured output in process variables per the central schema.
- `ReconciliationEvaluationWorker` implements job type `reconciliation.ai.evaluate`: evaluates MCP reconciliation results, reviews unmatched transactions, identifies additional matching opportunities, evaluates confidence scores (`reconciliationConfidence`), and determines whether additional reconciliation is necessary.
- Neither AI worker implements authoritative extraction, normalization, matching, validation, or discrepancy detection — those remain delegated to the MCP server through the Step 3 workers.
- Bedrock integration uses configurable model identifiers and AWS credentials from externalized configuration — never hardcoded.
- The explicit BPMN iteration mechanism routes the Ad-Hoc Subprocess output to evaluation, returns to Step 3 when further reconciliation is required, and continues to Step 5 when reconciliation is complete.
- `iterationCount` is maintained as a process variable incremented on each pass; `maximumIterations` is configurable and enforced — reaching the limit forces loop exit, recorded in process variables and audit logs, making infinite execution impossible by construction.
- Loop gateway conditions are mutually exclusive and exhaustive with a safe default path.
- Bedrock failures are handled per epic reliability requirements — transient failures retry, malformed output surfaces as a distinct failure.
- Tests cover successful analysis/evaluation output mapping with a stubbed Bedrock endpoint, single-pass completion, multi-pass improvement, exit on completion, and forced exit at the iteration limit.

## Dependencies

- Story 11.1 — architecture blueprint and variable schema.
- Story 11.2 — worker scaffolding and Bedrock configuration.
- Story 11.3 — executable BPMN skeleton hosting the iteration loop.
- Story 11.4 — MCP integration supplying the reconciliation results being evaluated.

## References

- Epic — [Implement and Deploy AI-Powered Financial Reconciliation Workflow](../../epics/epic-11-workflow.md), Section 3 Step 2 (AWS Bedrock AI Agent) and Step 4 (Iterative AI Reconciliation)
