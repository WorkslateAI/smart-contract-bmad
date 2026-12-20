# EPIC: Implement and Deploy AI-Powered Financial Reconciliation Workflow

## 1. Objective

Execute the implementation of a fully functional Camunda 8.10 BPMN 2.0 financial reconciliation workflow.

This is an implementation epic, not a design-only exercise.

BMAD must:
- Generate executable BPMN 2.0 XML.
- Implement Java 25 / Spring Boot job workers.
- Configure Camunda 8.10 process execution.
- Implement MCP client integration.
- Integrate AWS Bedrock for AI orchestration.
- Implement Kafka dispute-event publishing.
- Configure process variables and worker mappings.
- Generate automated integration and BPMN tests.
- Deploy and verify the complete workflow.

Do not stop after generating architecture, specifications, or stories. Execute the implementation and validate the results.

## 2. Technology Stack

| Component | Technology |
|---|---|
| Workflow Engine | Camunda 8.10 |
| BPMN | BPMN 2.0 |
| Application | Java 25 |
| Framework | Spring Boot |
| Workflow Workers | Zeebe Java Job Workers |
| AI / LLM | AWS Bedrock |
| AI Client | AWS SDK |
| MCP | MCP Java Client |
| MCP Server | http://localhost:8090/mcp |
| MCP Client | Claude |
| Messaging | Apache Kafka |
| Configuration | application.yml |
| Build | Maven |
| Testing | JUnit 5, Testcontainers |
| Deployment | Docker Compose |

## 3. Preserve the Seven-Stage BPMN Sequence

Implement the following process without changing its logical sequence.

### STEP 1 – Dual Process Entry

Implement two alternative process entry points:

A. User Form Start Event:
- Bank Statements
- Internal Ledger Transactions
- Customer Invoices

B. MCP Start:
- External Claude MCP client invokes internal `reconcile` tool.
- MCP server initiates the Camunda process.
- Accept the three document references or corresponding payloads.

Both entry paths must converge into the same downstream process through an Exclusive Gateway.

Implement Java integration for the MCP-to-Camunda process-start mechanism.

### STEP 2 – AWS Bedrock AI Agent

Implement a Java worker responsible for initial AI analysis.

Worker type:
`reconciliation.ai.analyze`

Responsibilities:
- Connect to AWS Bedrock.
- Read document references.
- Analyze document structures.
- Identify transaction attributes.
- Generate initial reconciliation context.
- Store structured output in process variables.

Use configurable Bedrock model identifiers and AWS credentials.

### STEP 3 – MCP-Driven Ad-Hoc Reconciliation Subprocess

Implement an executable BPMN Ad-Hoc Subprocess.

The subprocess must contain independently executable activities backed by Java workers.

Internal MCP endpoint:

`http://localhost:8090/mcp`

The Java MCP client must discover and invoke the corresponding internal tools.

Implement the following worker activities:

| Activity | Java Worker Type |
|---|---|
| Bank Transaction Extraction | `reconciliation.bank.extract` |
| Internal Ledger Extraction | `reconciliation.ledger.extract` |
| Invoice Transaction Extraction | `reconciliation.invoice.extract` |
| Transaction Normalization | `reconciliation.transaction.normalize` |
| Counterparty Identification | `reconciliation.counterparty.identify` |
| Transaction Correlation & Matching | `reconciliation.transaction.match` |
| Amount & Currency Validation | `reconciliation.amount.validate` |
| Date & Reference Validation | `reconciliation.date.validate` |
| Duplicate Detection | `reconciliation.duplicate.detect` |
| Missing Transaction Identification | `reconciliation.missing.identify` |
| Discrepancy Classification | `reconciliation.discrepancy.classify` |
| Evidence Generation | `reconciliation.evidence.generate` |

Each Java worker must:
1. Subscribe to its designated Zeebe job type.
2. Receive process variables.
3. Invoke the appropriate MCP tool.
4. Validate the MCP response.
5. Map the response into process variables.
6. Complete the Zeebe job.
7. Handle failures and retries.

Do not implement the actual reconciliation business logic exclusively inside the AI agent.

The MCP server remains responsible for reconciliation operations.

Java workers provide the orchestration and integration layer.

### STEP 4 – Iterative AI Reconciliation

Implement a Java worker:

`reconciliation.ai.evaluate`

Responsibilities:
- Evaluate MCP reconciliation results.
- Review unmatched transactions.
- Identify additional matching opportunities.
- Evaluate confidence scores.
- Determine whether additional reconciliation is necessary.

Implement an explicit BPMN iteration mechanism.

Requirements:
- Return to Step 3 when further reconciliation is required.
- Continue to Step 5 when reconciliation is complete.
- Maintain iteration counters.
- Configure maximum iteration limits.
- Prevent infinite loops.

### STEP 5 – Human Approval

Implement a Camunda User Task.

Present:
- Reconciliation summary.
- Matched transactions.
- Unmatched transactions.
- Disputed transactions.
- Financial differences.
- Confidence scores.
- Supporting evidence.

Capture:
- Approver identity.
- Approval decision.
- Comments.
- Approval timestamp.

Supported outcomes:
- APPROVED
- REJECTED
- INVESTIGATION_REQUIRED

### STEP 6 – Dispute Processing

Implement an Exclusive Gateway.

For disputed transactions, execute Java worker:

`reconciliation.kafka.publish-dispute`

Responsibilities:
- Construct structured Kafka events.
- Publish dispute transactions.
- Include transaction IDs and correlation IDs.
- Include financial differences and evidence references.
- Implement idempotency.
- Implement retry and failure handling.

For non-disputed transactions, bypass Kafka publication.

### STEP 7 – Consolidated Response to Claude

Implement Java worker:

`reconciliation.response.publish`

Responsibilities:
- Consolidate reconciliation results.
- Generate structured JSON response.
- Include execution ID and process status.
- Include matched, unmatched and disputed counts.
- Include financial reconciliation totals.
- Include approval information.
- Include Kafka publication status.
- Include evidence references.

Return the final response through the MCP `reconcile` interaction.

Support asynchronous completion using correlation IDs.

---

## 4. Java Worker Implementation Architecture

Create a dedicated Java worker application.

Suggested package structure:

com.workslate.reconciliation
|
+-- configuration
|   +-- CamundaConfiguration
|   +-- McpConfiguration
|   +-- BedrockConfiguration
|   +-- KafkaConfiguration
|
+-- workers
|   +-- DocumentValidationWorker
|   +-- InitialAnalysisWorker
|   +-- BankExtractionWorker
|   +-- LedgerExtractionWorker
|   +-- InvoiceExtractionWorker
|   +-- TransactionNormalizationWorker
|   +-- CounterpartyIdentificationWorker
|   +-- TransactionMatchingWorker
|   +-- AmountValidationWorker
|   +-- DateValidationWorker
|   +-- DuplicateDetectionWorker
|   +-- MissingTransactionWorker
|   +-- DiscrepancyClassificationWorker
|   +-- EvidenceGenerationWorker
|   +-- ReconciliationEvaluationWorker
|   +-- KafkaDisputeWorker
|   +-- FinalResponseWorker
|
+-- mcp
|   +-- McpClient
|   +-- McpToolRegistry
|   +-- McpToolInvoker
|
+-- ai
|   +-- BedrockClient
|   +-- ReconciliationAgent
|
+-- kafka
|   +-- DisputeEventProducer
|
+-- model
|   +-- ReconciliationContext
|   +-- Transaction
|   +-- ReconciliationResult
|   +-- DisputeEvent
|   +-- ApprovalDecision
|
+-- service
|   +-- ReconciliationService
|   +-- DocumentService
|   +-- ReconciliationResultService
|
+-- exception
|   +-- WorkerException
|   +-- McpInvocationException
|   +-- ReconciliationException

Use a reusable worker implementation pattern instead of duplicating job-handling logic.

Implement centralized:
- Job completion.
- Job failure.
- Retry handling.
- Exception mapping.
- Structured logging.
- Correlation ID propagation.

## 5. Configuration Requirements

Create environment-driven configuration using `application.yml`.

Include:

### Camunda
- Cluster connection.
- Gateway address.
- Authentication.
- Tenant configuration where applicable.
- Worker execution settings.
- Job timeout.
- Retry configuration.

### MCP
- Endpoint URL.
- Connection timeout.
- Request timeout.
- Authentication where required.
- Tool discovery.
- Tool invocation settings.

### AWS Bedrock
- AWS region.
- Model ID.
- Credentials provider.
- Connection timeout.
- Inference configuration.

### Kafka
- Bootstrap servers.
- Producer configuration.
- Dispute topic.
- Serialization.
- Delivery guarantees.
- Idempotency configuration.

All environment-specific values must be externally configurable.

Never hardcode credentials, tokens, endpoints or environment-specific secrets inside Java classes.

Provide:
- application.yml
- application-local.yml
- application-dev.yml
- application-prod.yml
- .env.example

## 6. BPMN Implementation

Generate the actual executable BPMN XML.

Requirements:
- Preserve all seven stages.
- Preserve both process entry paths.
- Implement the Exclusive Gateways.
- Implement the Ad-Hoc Subprocess.
- Configure Java worker task types.
- Configure all required process-variable mappings.
- Implement the AI iteration loop.
- Implement the User Task.
- Implement Kafka dispute routing.
- Implement final response handling.

Every Java worker task must have a corresponding BPMN task definition.

Worker types must match exactly between BPMN XML and Java implementations.

Do not replace the requested workflow with a generic service-task diagram.

## 7. Process Variables

Create centralized typed process-variable models.

Include:

- executionId
- correlationId
- bankStatementReferences
- ledgerReferences
- invoiceReferences
- extractedBankTransactions
- extractedLedgerTransactions
- extractedInvoiceTransactions
- normalizedTransactions
- counterpartyMappings
- matchedTransactions
- unmatchedTransactions
- disputedTransactions
- reconciliationExceptions
- reconciliationEvidence
- reconciliationConfidence
- iterationCount
- maximumIterations
- reconciliationStatus
- approvalDecision
- approverIdentity
- disputePublicationStatus
- finalReconciliationResponse

Avoid inconsistent variable names between BPMN and Java workers.

## 8. Error Handling and Reliability

Implement:
- Zeebe job retries.
- Exponential backoff where appropriate.
- BPMN boundary error events.
- Technical versus business exceptions.
- MCP connection failures.
- AWS Bedrock failures.
- Kafka publication failures.
- Worker timeout handling.
- Duplicate execution prevention.
- Idempotent processing.
- Structured audit logging.

Do not silently swallow worker exceptions.

## 9. BMAD Execution Instructions

Execute the following BMAD development lifecycle:

1. Analyze the existing repository and identify its current architecture.
2. Inspect existing Camunda, Spring Boot and MCP implementations.
3. Generate or update the PRD and architecture artifacts.
4. Create the implementation epic and development stories.
5. Generate executable BPMN XML.
6. Implement Java 25 / Spring Boot workers.
7. Implement MCP client integration.
8. Implement AWS Bedrock integration.
9. Implement Kafka integration.
10. Implement externalized configuration.
11. Create unit and integration tests.
12. Validate BPMN XML against Camunda 8.10.
13. Deploy the application and workflow.
14. Execute an end-to-end reconciliation test.
15. Generate implementation and deployment documentation.

Reuse existing repository components where appropriate.

Do not create duplicate infrastructure or replace working implementations without justification.

If an integration is unavailable, implement its adapter and clearly document the missing runtime dependency. Do not simulate successful external operations.

## 10. Automated Testing

Implement tests covering:

- BPMN deployment.
- Both process entry points.
- Document validation.
- Every Java worker.
- MCP tool discovery and invocation.
- AWS Bedrock integration.
- Ad-Hoc Subprocess execution.
- Reconciliation iteration.
- Maximum iteration handling.
- Human approval.
- Kafka dispute publication.
- Final MCP response.
- Retry and failure scenarios.

Provide an end-to-end test using representative bank statements, ledger transactions and invoices.

## 11. Final Deliverables

BMAD must produce:

1. Executable BPMN XML.
2. Java 25 / Spring Boot application.
3. Complete Java job worker implementations.
4. MCP Java client integration.
5. AWS Bedrock integration.
6. Kafka producer implementation.
7. application.yml and environment configurations.
8. Centralized process-variable definitions.
9. Unit and integration tests.
10. Docker Compose deployment configuration.
11. BPMN architecture diagram.
12. README with build, deployment and execution instructions.

## 12. Definition of Done

The epic is complete only when:

- BPMN XML deploys successfully to Camunda 8.10.
- Both entry paths initiate the same reconciliation process.
- Java workers successfully subscribe to their job types.
- MCP tools are discovered and invoked.
- Reconciliation operations execute through MCP.
- AWS Bedrock performs AI analysis and evaluation.
- The Ad-Hoc Subprocess executes its selected activities.
- The iteration mechanism works and exits correctly.
- Human approval is captured.
- Disputed transactions are published to Kafka.
- Non-disputed transactions bypass Kafka.
- Claude receives the consolidated structured response.
- Automated tests pass.
- Deployment instructions are verified.

**Final instruction to BMAD:**

Do not deliver a conceptual solution, architecture-only proposal, or placeholder Java classes.

Implement the actual BPMN workflow, Java workers, integrations and configuration in the repository.

Run the build, execute tests, deploy the BPMN process and verify the end-to-end workflow.

Report completed implementation items, test results, deployment status and any remaining blockers.