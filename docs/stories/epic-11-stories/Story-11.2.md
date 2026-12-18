# Story 11.2 — Dual Process Entry Points: Form Start Event and MCP Trigger

**Story Points:** 8
**Status:** Ready

As a workflow implementer,
I want two independent process entry points (user form submission and MCP tool trigger) converging into a single exclusive gateway,
so that either path can initiate the same downstream reconciliation process.

## Acceptance Criteria

- A BPMN form start event is created accepting exactly three file inputs: bank statements, internal ledger transactions, customer invoices.
- File type, file availability, and metadata validation is implemented at intake.
- File references are stored in process variables per the central schema (Story 11.1) and are accessible to downstream AI processing stages.
- An MCP tool named `reconcile-transfer` is exposed; Claude can invoke it to start the reconciliation workflow.
- The MCP entry point accepts the three document references or corresponding file payloads through the MCP request.
- The MCP-to-Camunda integration uses a supported process-start mechanism (e.g. message start event or process instantiation via Zeebe API).
- Both paths converge into a single exclusive gateway ensuring either path initiates the identical downstream process.
- The entry paths are alternatives, not simultaneously executing parallel tasks — no parallel gateway is introduced at entry.
- Integration tests verify process instantiation from both entry paths with correct variable initialization.

## Dependencies

- Story 11.1 — process design and variable schema.
- Epic 10 reconciliation MCP platform provides the document payloads.

## References

- Epic — [Camunda BPMN Reconciliation Workflow](../../epics/epic-11-workflow.md), Step 1
