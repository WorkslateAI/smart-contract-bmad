# Story 11.3 — AWS Bedrock AI Agent Task: Initial Data Analysis

**Story Points:** 8
**Status:** Ready

As a workflow implementer,
I want a Camunda AI agent task connected to AWS Bedrock that performs initial analysis of the three input documents,
so that a normalized reconciliation context is established before detailed matching begins.

## Acceptance Criteria

- A Camunda AI agent task is configured and connected to the configured AWS Bedrock LLM.
- The agent accesses the three input documents via the process variables established in Story 11.2.
- The agent understands document structures and financial transaction data, and extracts relevant transaction information.
- The agent identifies data inconsistencies, missing fields, and potential matching keys.
- The agent establishes the initial reconciliation context.
- Agent output includes: normalized transaction context, document metadata, initial transaction classifications, and reconciliation process variables per the central schema.
- Output is passed to Step 3 (ad-hoc subprocess) with explicit input/output variable mappings.
- The Bedrock integration contract (model, region, credentials handling, timeouts) is documented.
- Technical failure handling (Bedrock unavailable, throttling, malformed response) is implemented via retry policy or boundary error event.
- Unit/integration tests cover the agent task configuration and output variable contract.

## Dependencies

- Story 11.2 — entry points supply document references.

## References

- Epic — [Camunda BPMN Reconciliation Workflow](../../epics/epic-11-workflow.md), Step 2
