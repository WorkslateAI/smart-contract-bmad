# Story 11.10 — BPMN Validation and End-to-End Deployment Verification

**Story Points:** 5
**Status:** Ready

As a platform engineer,
I want the complete BPMN workflow validated against Camunda 8.10 compatibility requirements and verified end to end on the containerized deployment,
so that the deliverable is a deployable, executable workflow rather than a conceptual diagram.

## Acceptance Criteria

- The generated BPMN XML is validated against Camunda 8.10 compatibility requirements (correct extensions for start events, exclusive gateways, ad-hoc subprocess, AI agent task, user task, sequence flows, looping mechanism, message events).
- Every element has valid incoming/outgoing connections; no disconnected BPMN elements exist.
- Gateway conditions are mutually exclusive.
- The iteration loop has a valid exit path and enforced maximum iteration limit.
- All process variables are explicitly mapped per the central schema.
- MCP and Kafka integrations have defined, documented contracts.
- The workflow is deployed to the Camunda 8 Docker Compose environment from Epic 9 and executes end to end: form-started path and MCP-started path each complete all seven stages.
- An end-to-end test exercises a full reconciliation with fixture documents, including human approval completion and Kafka dispute publication verification.
- Validation failures produce actionable error output (element ID, violation, remediation hint).
- Deployment and validation steps are documented in the project README or deployment docs.

## Dependencies

- Stories 11.2–11.9 — this story verifies the complete assembled workflow.
- Epic 9 — containerized Camunda environment.

## References

- Epic — [Camunda BPMN Reconciliation Workflow](../../epics/epic-11-workflow.md), Validation and Final Acceptance Criteria
