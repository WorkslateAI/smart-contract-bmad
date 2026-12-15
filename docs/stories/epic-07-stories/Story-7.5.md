# Story 7.5 — Database-backed inbox idempotency

**Status:** Done ? KafkaMessageInbox entity, repository, InboxProcessingStatus (RECEIVED/PROCESSING/COMPLETED), and KafkaIdempotencyService with atomic-claim semantics exist; KafkaIdempotencyServiceTest covers duplicate-claim safety. Verified 2026-12.

**Story Points:** 5

As a backend engineer,
I want a `kafka_message_inbox` table with an atomic insert-based deduplication flow,
so that duplicate deliveries never trigger duplicate business execution.

## Acceptance Criteria

- A migration creates `kafka_message_inbox` with the columns defined in the epic (id, message_id, topic, partition_id, offset_id, message_key, payload_hash, processing_status, received_at, processed_at, error_message) and a unique constraint on `message_id`; `InboxProcessingStatus` covers RECEIVED / PROCESSING / COMPLETED.
- `KafkaIdempotencyService` claims new messages via atomic insert; concurrent duplicate claims resolve safely through the unique constraint — there is no check-then-insert race.
- A message already COMPLETED skips business processing and the consumer acknowledges immediately; a stale non-COMPLETED record is eligible for reprocessing instead of being stuck.
- Inbox insert and status updates participate in the same database transaction as business changes, so a rollback leaves both sides consistent.
- `error_message` records the last processing failure for observability and DLT-correlation.
- Tests cover first delivery, exact duplicate delivery, concurrent duplicate delivery (unique-constraint race), and resume-after-crash semantics.

## Dependencies

- Stories 7.1, 7.2, and 7.4 (configuration, message id, consumer calling the inbox).

## References

- Epic — [Kafka Integration – Reliable Contract Message Consumption](../../epics/epic-07-kafka-integration.md), §3 Idempotent Consumer, §5, AC-04, AC-07
