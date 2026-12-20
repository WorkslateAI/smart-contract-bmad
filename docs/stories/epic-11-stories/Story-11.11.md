# Story 11.11 — Automated Testing, BPMN Validation, Deployment, and End-to-End Verification

**Story Points:** 8
**Status:** Ready

As a workflow architect,
I want the complete workflow validated, tested, deployed via Docker Compose, and verified end to end on a running Camunda 8.10 cluster,
so that the epic delivers a deployable, executable implementation rather than a conceptual solution.

## Acceptance Criteria

- The BPMN XML is validated against Camunda 8.10 compatibility requirements: every element has valid incoming/outgoing connections, no disconnected elements exist, gateway conditions are mutually exclusive across all gateways, and the iteration loop has a valid exit path with enforced maximum iterations.
- Validation confirms worker types match exactly between BPMN XML and Java implementations, and all process variables are explicitly mapped against the central schema — no unmapped producers or consumers.
- Validation confirms the exact seven-stage logical sequence is preserved and the workflow is not a generic service-task-only substitution.
- The automated JUnit 5 / Testcontainers test suite covers: BPMN deployment, both process entry points, document validation, every Java worker, MCP tool discovery and invocation, AWS Bedrock integration, Ad-Hoc Subprocess execution, reconciliation iteration, maximum iteration handling, human approval, Kafka dispute publication, final MCP response, and retry/failure scenarios.
- An end-to-end test executes with representative bank statements, ledger transactions, and invoices through both entry paths.
- Docker Compose deployment configuration is provided covering the worker application, Camunda 8.10, Kafka, and the MCP server dependency.
- The process is deployed to the containerized environment and executed end to end: once via the form entry path and once via the MCP-initiated path, with Claude receiving the consolidated structured response.
- End-to-end verification evidence (process instance IDs, variable snapshots, Kafka topic records, final structured response) is captured and attached to the story.
- A README documents build, deployment, and execution instructions; deployment instructions are verified by execution.
- The epic Definition of Done checklist is verified item by item; validation findings are resolved in the implementation itself — no downstream workarounds or simulated external operations.

## Dependencies

- Stories 11.2 through 11.10 — all implementation stories complete.

## References

- Epic — [Implement and Deploy AI-Powered Financial Reconciliation Workflow](../../epics/epic-11-workflow.md), Sections 10 (Automated Testing), 11 (Final Deliverables), and 12 (Definition of Done)
