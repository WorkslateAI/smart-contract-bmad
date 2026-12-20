# Story 11.1 — Architecture Blueprint, Worker-Type Catalog, and Central Process-Variable Schema

**Story Points:** 5
**Status:** Ready

As a workflow architect,
I want the seven-stage reconciliation process blueprinted with an architecture diagram, a catalog of the exact Java worker types, and a central typed process-variable schema,
so that all implementation stories share one authoritative contract and worker types match exactly between BPMN XML and Java implementations.

## Acceptance Criteria

- A workflow architecture diagram is produced showing all seven stages in the exact epic sequence: dual entry convergence → AWS Bedrock AI analysis → MCP-driven Ad-Hoc Subprocess → iterative AI evaluation loop → human approval → dispute gateway/Kafka → consolidated response to Claude.
- The diagram depicts both entry paths (User Form Start Event; MCP start where the external Claude MCP client invokes the internal `reconcile` tool and the MCP server initiates the Camunda process) converging through a single Exclusive Gateway — alternative starts, never parallel execution.
- A worker-type catalog is defined listing every Zeebe job type exactly as it will appear in both BPMN XML and Java code: `reconciliation.ai.analyze`, `reconciliation.ai.evaluate`, `reconciliation.kafka.publish-dispute`, `reconciliation.response.publish`, and the twelve ad-hoc activity types (`reconciliation.bank.extract`, `reconciliation.ledger.extract`, `reconciliation.invoice.extract`, `reconciliation.transaction.normalize`, `reconciliation.counterparty.identify`, `reconciliation.transaction.match`, `reconciliation.amount.validate`, `reconciliation.date.validate`, `reconciliation.duplicate.detect`, `reconciliation.missing.identify`, `reconciliation.discrepancy.classify`, `reconciliation.evidence.generate`).
- A central typed process-variable schema is defined covering the epic variable set: `executionId`, `correlationId`, `bankStatementReferences`, `ledgerReferences`, `invoiceReferences`, `extractedBankTransactions`, `extractedLedgerTransactions`, `extractedInvoiceTransactions`, `normalizedTransactions`, `counterpartyMappings`, `matchedTransactions`, `unmatchedTransactions`, `disputedTransactions`, `reconciliationExceptions`, `reconciliationEvidence`, `reconciliationConfidence`, `iterationCount`, `maximumIterations`, `reconciliationStatus`, `approvalDecision`, `approverIdentity`, `disputePublicationStatus`, `finalReconciliationResponse`.
- Each process variable has a declared name, type, producing worker/element, and consuming worker/element(s) — no inconsistent variable names between BPMN and Java workers.
- Naming conventions for BPMN element IDs, worker types, process variables, and correlation keys are documented.
- The existing architecture artifacts under `docs/architecture/epic-11/` are reconciled with the implementation epic (Java 25 / Spring Boot workers, Gradle, MCP Java client) or superseded by updated artifacts.
- The design preserves the exact logical sequence of the seven stages — no merged stages, no unnecessary gateways, no generic service-task-only substitution.
- The design artifacts are stored under `docs/` and referenced by all subsequent epic-11 stories.

## Dependencies

- None — this story seeds the rest of the epic.

## References

- Epic — [Implement and Deploy AI-Powered Financial Reconciliation Workflow](../../epics/epic-11-workflow.md), Sections 3 (Seven-Stage Sequence), 4 (Worker Architecture), 6 (BPMN Implementation), and 7 (Process Variables)
