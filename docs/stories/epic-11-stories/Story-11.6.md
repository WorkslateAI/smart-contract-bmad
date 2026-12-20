# Story 11.6 — Ad-Hoc Subprocess: Twelve MCP-Backed Reconciliation Workers

**Story Points:** 13
**Status:** Ready

As a reconciliation platform engineer,
I want the executable Ad-Hoc Subprocess populated with twelve independently executable Java workers that delegate reconciliation operations to internal MCP tools,
so that reconciliation logic stays in the MCP server while Java workers provide the orchestration and integration layer.

## Acceptance Criteria

- The BPMN Ad-Hoc Subprocess contains twelve explicit service-task activities, each bound to its exact worker type: `reconciliation.bank.extract`, `reconciliation.ledger.extract`, `reconciliation.invoice.extract`, `reconciliation.transaction.normalize`, `reconciliation.counterparty.identify`, `reconciliation.transaction.match`, `reconciliation.amount.validate`, `reconciliation.date.validate`, `reconciliation.duplicate.detect`, `reconciliation.missing.identify`, `reconciliation.discrepancy.classify`, `reconciliation.evidence.generate`.
- Each worker is implemented per the epic package structure (`BankExtractionWorker`, `LedgerExtractionWorker`, `InvoiceExtractionWorker`, `TransactionNormalizationWorker`, `CounterpartyIdentificationWorker`, `TransactionMatchingWorker`, `AmountValidationWorker`, `DateValidationWorker`, `DuplicateDetectionWorker`, `MissingTransactionWorker`, `DiscrepancyClassificationWorker`, `EvidenceGenerationWorker`) using the reusable worker pattern from Story 11.2.
- Every worker implements the epic-mandated job behavior: subscribe to its designated Zeebe job type, receive process variables, invoke the appropriate MCP tool through the Story 11.4 MCP client, validate the MCP response, map the response into process variables, complete the Zeebe job, and handle failures and retries.
- Actual reconciliation business logic is not implemented inside the Java workers or the AI agent — the MCP server remains responsible for reconciliation operations; Java workers provide orchestration and integration only.
- Activities are independently executable and selectable based on the reconciliation context; independent activities may execute in parallel where dependencies permit while required dependencies are enforced (matching waits for extraction and normalization).
- Intermediate activity results are preserved in process variables per the central schema (`extractedBankTransactions`, `extractedLedgerTransactions`, `extractedInvoiceTransactions`, `normalizedTransactions`, `counterpartyMappings`, `matchedTransactions`, `unmatchedTransactions`, `reconciliationExceptions`, `reconciliationEvidence`).
- Transaction-level traceability is maintained across all activities using unique transaction identifiers.
- Consolidated subprocess output includes matched transactions, unmatched transactions, disputed transactions, reconciliation exceptions, supporting evidence (including proposed journal entries), confidence scores, and consolidated findings — mapped back for the Step 4 evaluation worker.
- Tests demonstrate each worker's subscribe-invoke-validate-map-complete behavior, dependency enforcement, parallel-eligible execution where applicable, and MCP contract conformance for all twelve activities.

## Dependencies

- Story 11.1 — worker-type catalog and variable schema.
- Story 11.2 — reusable worker pattern.
- Story 11.3 — executable BPMN Ad-Hoc Subprocess skeleton.
- Story 11.4 — MCP Java client the workers invoke.

## References

- Epic — [Implement and Deploy AI-Powered Financial Reconciliation Workflow](../../epics/epic-11-workflow.md), Section 3 Step 3 (MCP-Driven Ad-Hoc Reconciliation Subprocess) and Section 4 (Java Worker Implementation Architecture)
