# Story 7.6 — Transactional contract processing flow

**Status:** Done ? ContractProcessingService implements the transactional process flow with retryable/non-retryable exception separation; ContractProcessingServiceTest plus the pipeline integration test verify rollback and redelivery-skip behavior. Verified 2026-12.

**Story Points:** 5

As a backend engineer,
I want `ContractProcessingService` to validate, process, and persist contract initialization inside one transaction before the consumer acknowledges,
so that business state and inbox state commit or roll back atomically.

## Acceptance Criteria

- `ContractProcessingService.process(record)` runs validation, business processing, inbox completion, and persistence within a single database transaction; Kafka acknowledgment happens strictly after commit.
- Validation failures raise non-retryable exceptions; downstream and infrastructure failures raise retryable exceptions consistent with the taxonomy used by Story 7.7.
- A crash after database commit but before acknowledgment is safe: redelivery finds the COMPLETED inbox row and skips re-execution — no duplicate business effect.
- Processing emits the correlation context (message id, topic, partition, offset, attempt) consumed by Story 7.9 observability.
- Integration tests prove successful end-to-end processing, rollback on business failure, and no duplicate side effect on forced redelivery.

## Dependencies

- Stories 7.4 and 7.5 (consumer ack flow, inbox idempotency).

## References

- Epic — [Kafka Integration – Reliable Contract Message Consumption](../../epics/epic-07-kafka-integration.md), §3.2 Idempotency Processing Flow, §5 Transaction and Delivery Guarantees, AC-03, AC-04, AC-07
