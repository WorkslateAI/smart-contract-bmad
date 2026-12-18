# BMAD PROMPT: Design and Implement Camunda BPMN Reconciliation Workflow

## Objective

Design and implement an executable Camunda 8 BPMN 2.0 workflow for an AI-powered financial reconciliation process.

The workflow must follow the seven stages below in the exact sequence specified. Generate valid BPMN XML, implementation configuration, service integrations, and process-variable mappings.

Do not change the workflow sequence, merge stages, or introduce unnecessary gateways.

**Technology Stack:**
- Camunda 8.10
- BPMN 2.0
- AWS Bedrock (LLM)
- Model Context Protocol (MCP)
- Claude as MCP client
- Apache Kafka
- Java 25 / Spring Boot
- External task integrations where appropriate

---

## STEP 1 – Dual Process Entry Points

Create two independent process entry points that converge into a single Exclusive Gateway.

### Path A: User Form Submission
- Create a BPMN Form Start Event.
- The form must accept exactly three file inputs:
  1. Bank Statements
  2. Internal Ledger Transactions
  3. Customer Invoices
- Validate file types, file availability, and metadata.
- Store file references in process variables.
- Make the uploaded documents accessible to subsequent AI processing stages.

### Path B: MCP Trigger from Claude
- Create an MCP-triggered process entry point.
- Expose an MCP tool named `reconcile-transfer`.
- Claude invokes this tool to initiate the reconciliation workflow.
- Accept the three document references or corresponding file payloads through the MCP request.
- Implement the MCP-to-Camunda integration using a supported process-start mechanism.

### Gateway
Both paths must converge into a single Exclusive Gateway.

The gateway must ensure that either entry path can initiate the same downstream reconciliation process.

**Important:** These are alternative process entry paths, not simultaneously executing parallel tasks.

---

## STEP 2 – AI Agent: Initial Data Analysis

Create a Camunda AI Agent Task connected to AWS Bedrock.

Responsibilities:
- Connect to the configured AWS Bedrock LLM.
- Access the three input documents.
- Understand document structures and financial transaction data.
- Extract relevant transaction information.
- Identify data inconsistencies, missing fields, and potential matching keys.
- Establish the initial reconciliation context.

Expected output:
- Normalized transaction context.
- Document metadata.
- Initial transaction classifications.
- Reconciliation process variables.

The AI Agent must pass its output to Step 3.

---

## STEP 3 – Ad-Hoc Subprocess: MCP-Based Reconciliation

Create an Ad-Hoc Subprocess containing AI-assisted reconciliation activities.

The subprocess must coordinate with internal MCP tools to execute the reconciliation operations.

Activities must be independently executable and selectable based on the reconciliation context.

Include the following logical activities:

1. Bank transaction extraction.
2. Internal ledger transaction extraction.
3. Invoice transaction extraction.
4. Transaction normalization.
5. Counterparty identification.
6. Transaction correlation and matching.
7. Amount and currency validation.
8. Date and reference validation.
9. Duplicate transaction detection.
10. Missing transaction identification.
11. Discrepancy and exception classification.
12. Reconciliation evidence generation.

MCP Integration:
- Each logical activity must be mapped to an appropriate internal MCP tool.
- Define MCP tool input/output contracts.
- Maintain transaction-level traceability.
- Preserve intermediate results in process variables.
- Allow activities to execute in the appropriate order or independently where dependencies permit.

Expected output:
- Matched transactions.
- Unmatched transactions.
- Disputed transactions.
- Reconciliation exceptions.
- Supporting evidence.
- Confidence scores.
- Consolidated reconciliation findings.

The subprocess must return its results to Step 4.

---

## STEP 4 – AI Agent: Iterative Reconciliation

Route the output of Step 3 back into the AI Agent defined in Step 2.

The AI Agent must:
- Consume the results from the Ad-Hoc Subprocess.
- Re-evaluate transaction correlations.
- Review unmatched and disputed transactions.
- Identify additional matching opportunities.
- Determine whether further MCP activities are required.
- Update reconciliation confidence and evidence.

Implement a controlled iteration mechanism.

If additional reconciliation is required:
- Return to Step 3.
- Execute the required MCP activities.
- Return to Step 4 for AI evaluation.

If reconciliation is complete:
- Exit the iteration loop.
- Continue to Step 5.

Implement explicit loop-exit conditions, iteration tracking, and maximum iteration limits to prevent infinite execution.

---

## STEP 5 – Human Approval

Create a Camunda User Task for reconciliation approval.

The approval task must present:
- Consolidated reconciliation summary.
- Matched transaction details.
- Unmatched transactions.
- Disputed transactions.
- Financial differences.
- AI confidence scores.
- Supporting reconciliation evidence.

Approval outcomes:
- Approved.
- Rejected.
- Requires additional investigation.

Persist the approver identity, timestamp, decision, and comments.

Route the completed approval decision to Step 6.

---

## STEP 6 – Exclusive Gateway: Dispute Processing

Create an Exclusive Gateway to evaluate the reconciliation approval results and transaction dispute status.

Implement the following routing:

### Route A: Disputed Transactions
- Identify disputed transactions.
- Construct a structured Kafka message.
- Publish the dispute event to the configured Kafka topic.
- Include transaction identifiers, dispute classifications, financial differences, evidence references, and correlation IDs.
- Ensure message delivery and retry handling.
- Maintain idempotency to prevent duplicate dispute events.

### Route B: No Disputed Transactions
- Skip dispute-event publication.
- Continue directly to the final response stage.

Do not publish approved, non-disputed transactions as dispute events.

---

## STEP 7 – Consolidated Response to Claude

Create the final response stage to return the completed reconciliation results to Claude through the MCP client interaction.

The response must contain:

1. Reconciliation execution ID.
2. Overall reconciliation status.
3. Source document references.
4. Total transactions processed.
5. Matched transaction count.
6. Unmatched transaction count.
7. Disputed transaction count.
8. Total matched financial value.
9. Total discrepancy value.
10. Approval status and approver details.
11. Kafka dispute publication status.
12. Reconciliation evidence references.
13. Execution timestamps.

Expose the final response through the MCP tool interaction associated with `reconcile-transfer`.

Ensure that Claude receives a structured response rather than an unformatted text result.

For asynchronous execution, implement a correlation-based completion response mechanism. For synchronous execution, return the result only when the workflow has completed.

---

# BPMN IMPLEMENTATION REQUIREMENTS

Generate the following deliverables:

### 1. BPMN Workflow
- Executable BPMN 2.0 XML.
- Valid Camunda 8.10 extensions.
- Correct Start Events.
- Correct Exclusive Gateways.
- Correct Ad-Hoc Subprocess.
- Correct AI Agent Task configuration.
- Correct User Task.
- Correct Sequence Flows.
- Correct looping mechanism.
- Correct Message Events where required.

### 2. Process Architecture
Generate a workflow architecture diagram showing all seven stages and both entry paths.

### 3. Process Variables
Define a central process-variable schema covering:
- Input documents.
- Extracted transaction data.
- Normalized financial records.
- MCP execution results.
- AI analysis.
- Reconciliation findings.
- Approval decisions.
- Dispute events.
- Final response.

### 4. Integration Contracts
Define:
- MCP tool `reconcile-transfer`.
- Internal MCP tool contracts.
- AWS Bedrock integration.
- Kafka producer contract.
- Claude response contract.

### 5. Error Handling
Implement:
- Boundary error events where appropriate.
- Retry policies.
- Technical failure handling.
- Business exception handling.
- Timeout handling.
- Idempotency.
- Audit logging.

### 6. Validation
Validate the generated BPMN XML against Camunda 8.10 compatibility requirements.

Ensure:
- Every element has a valid incoming/outgoing connection.
- Gateway conditions are mutually exclusive.
- The iteration loop has a valid exit path.
- All process variables are explicitly mapped.
- MCP and Kafka integrations have defined contracts.
- No disconnected BPMN elements exist.

## FINAL ACCEPTANCE CRITERIA

The final workflow must preserve this exact logical sequence:

**STEP 1:** Form Start Event + MCP Start Event → Exclusive Gateway

**STEP 2:** AWS Bedrock AI Agent

**STEP 3:** Ad-Hoc Subprocess → Internal MCP Reconciliation Tools

**STEP 4:** Return to AI Agent → Evaluate → Loop to Step 3 or Continue

**STEP 5:** Human Approval

**STEP 6:** Exclusive Gateway → Disputed Transactions → Kafka

**STEP 7:** Consolidated Reconciliation Response → Claude MCP Client

Do not substitute a generic service-task-only workflow for the requested AI orchestration.

Do not omit any of the seven stages.

Deliver a deployable, executable BPMN workflow rather than just a conceptual diagram.