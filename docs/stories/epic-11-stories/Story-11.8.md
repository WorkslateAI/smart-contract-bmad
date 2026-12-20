# Story 11.8 — Dispute Gateway and Kafka Dispute Publication Worker

**Story Points:** 5
**Status:** Ready

As a reconciliation platform engineer,
I want the Step 6 Exclusive Gateway routing disputed transactions to the `reconciliation.kafka.publish-dispute` worker and bypassing publication otherwise,
so that downstream systems receive exactly one idempotent dispute event per disputed transaction and nothing else.

## Acceptance Criteria

- An Exclusive Gateway evaluates approval results and transaction dispute status with mutually exclusive and exhaustive conditions.
- Route A (disputed transactions present): `KafkaDisputeWorker` implements job type `reconciliation.kafka.publish-dispute` using the reusable worker pattern — constructs structured Kafka events, publishes dispute transactions to the configured dispute topic, and includes transaction IDs, correlation IDs, financial differences, and evidence references in every event.
- Route B (no disputed transactions): bypasses Kafka publication and continues directly to the final response stage.
- Approved, non-disputed transactions are never published as dispute events.
- Idempotency is implemented so retried or repeated worker executions never produce duplicate dispute events (deterministic event keys plus producer idempotence configuration).
- Retry and failure handling distinguish transient broker failures (job retry with backoff) from permanent failures (BPMN error / recorded failure status) per the epic reliability requirements.
- Kafka producer configuration — bootstrap servers, dispute topic, serialization, delivery guarantees, idempotency — is fully externalized per the Story 11.2 configuration.
- The Kafka producer contract (topic, key, value schema, headers) is documented.
- `disputePublicationStatus` is written to process variables per the central schema for consumption by the final response worker.
- Tests using Testcontainers Kafka cover: publication with disputes, bypass without disputes, idempotency on retry, non-disputed transactions never being published, and producer failure handling.

## Dependencies

- Story 11.1 — variable schema.
- Story 11.2 — Kafka configuration and reusable worker pattern.
- Story 11.7 — approval decision feeding the gateway.

## References

- Epic — [Implement and Deploy AI-Powered Financial Reconciliation Workflow](../../epics/epic-11-workflow.md), Section 3 Step 6 (Dispute Processing) and Section 5 (Kafka Configuration)
