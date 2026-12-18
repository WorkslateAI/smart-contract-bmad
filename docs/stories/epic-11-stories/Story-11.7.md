# Story 11.7 — Dispute Gateway and Kafka Dispute Event Publication

**Story Points:** 8
**Status:** Ready

As a workflow implementer,
I want an exclusive gateway that evaluates approval results and publishes dispute events to Kafka only for disputed transactions,
so that downstream systems are notified of disputes reliably without spurious events.

## Acceptance Criteria

- An exclusive gateway evaluates the reconciliation approval results and transaction dispute status.
- Route A (disputed transactions): identifies disputed transactions, constructs a structured Kafka message, and publishes the dispute event to the configured Kafka topic.
- The dispute message includes: transaction identifiers, dispute classifications, financial differences, evidence references, and correlation IDs.
- Message delivery guarantees and retry handling are implemented for the Kafka publication.
- Idempotency is enforced to prevent duplicate dispute events (e.g. deterministic event keys or deduplication store).
- Route B (no disputed transactions): skips dispute-event publication and continues directly to the final response stage.
- Approved, non-disputed transactions are never published as dispute events.
- Gateway conditions are mutually exclusive and cover all outcomes (including the "requires additional investigation" approval outcome).
- The Kafka producer contract (topic, key, schema, headers) is documented.
- Integration tests verify publication on the dispute route, non-publication on the clean route, and idempotent republish behavior.

## Dependencies

- Story 11.6 — approval decision feeds the gateway.
- Epic 7 Kafka integration patterns are reused where applicable.

## References

- Epic — [Camunda BPMN Reconciliation Workflow](../../epics/epic-11-workflow.md), Step 6
