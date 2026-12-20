# Story 11.3 — Executable BPMN XML with Dual Process Entry Points

**Story Points:** 8
**Status:** Ready

As a financial operations user,
I want the executable BPMN 2.0 workflow generated with both a form-based and an MCP-based process entry converging into one downstream process,
so that both human users and Claude initiate the identical reconciliation workflow through a deployable process definition.

## Acceptance Criteria

- Executable BPMN 2.0 XML is generated — valid against Camunda 8.10 — covering the full seven-stage skeleton: entry convergence, AI analysis task, Ad-Hoc Subprocess, iteration loop, user task, dispute gateway, Kafka publication task, and final response task, all wired with correct sequence flows.
- Every service task in the BPMN carries a Zeebe task definition whose type exactly matches the Story 11.1 worker-type catalog (`reconciliation.ai.analyze`, the twelve `reconciliation.*` activity types, `reconciliation.ai.evaluate`, `reconciliation.kafka.publish-dispute`, `reconciliation.response.publish`).
- A Form Start Event accepts exactly three file inputs: Bank Statements, Internal Ledger Transactions, and Customer Invoices; submission validates file types, availability, and metadata before process variables are populated.
- A second, independent start supports the MCP path: the external Claude MCP client invokes the internal `reconcile` tool and the MCP server initiates the Camunda process, accepting the three document references or corresponding payloads.
- Java integration implements the MCP-to-Camunda process-start mechanism using a supported Camunda 8 mechanism (e.g., message start event with correlation) — not a workaround.
- Both entry paths initialize the same central-schema input variables (`bankStatementReferences`, `ledgerReferences`, `invoiceReferences`, `correlationId`, `executionId`) and converge into a single Exclusive Gateway.
- The entry paths are alternative starts, not simultaneously executing parallel tasks — no parallel gateway is used.
- All required process-variable input/output mappings are configured in the XML per the central schema.
- The process definition deploys successfully to a Camunda 8.10 cluster.
- Integration tests demonstrate process instantiation via the form path and the MCP-initiated path converging on identical downstream state.

## Dependencies

- Story 11.1 — architecture blueprint, worker-type catalog, and variable schema.
- Story 11.2 — worker application scaffolding the BPMN task types bind to.

## References

- Epic — [Implement and Deploy AI-Powered Financial Reconciliation Workflow](../../epics/epic-11-workflow.md), Section 3 Step 1 (Dual Process Entry) and Section 6 (BPMN Implementation)
