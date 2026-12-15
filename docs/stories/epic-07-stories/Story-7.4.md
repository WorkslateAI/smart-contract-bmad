# Story 7.4 — Contract initialization consumer with manual acknowledgment

**Status:** Done ? ContractInitializationConsumer uses MANUAL_IMMEDIATE acknowledgment after processing success with enable-auto-commit=false; ContractInitializationConsumerTest verifies ordering. Verified 2026-12.

**Story Points:** 5

As a platform engineer,
I want a `@KafkaListener` consumer on `incoming.message.contracts.init` that acknowledges offsets only after successful processing,
so that failed messages stay eligible for redelivery and at-least-once semantics hold.

## Acceptance Criteria

- `ContractInitializationConsumer` subscribes to the configured topic under the configurable consumer group with `StringDeserializer` keys, JSON values, `enable-auto-commit=false`, configurable `auto-offset-reset`, `isolation.level=read_committed`, and `MANUAL_IMMEDIATE` acknowledgment.
- The listener accepts `ConsumerRecord` plus `Acknowledgment` and calls `acknowledge()` only after the processing service returns success — acknowledgment never precedes the database commit and never happens on failure.
- Listener concurrency, poll interval, `max.poll.records`, session timeout, and heartbeat are externally configurable; total processing time per poll stays below `max.poll.interval.ms`.
- Processing failure leaves the offset unacknowledged and delegates recovery to the configured error handler (Story 7.7).
- Tests verify offset commit occurs after successful processing only, and failed records are redelivered rather than committed.

## Dependencies

- Stories 7.1 and 7.2 (configuration, message model).

## References

- Epic — [Kafka Integration – Reliable Contract Message Consumption](../../epics/epic-07-kafka-integration.md), §2.3 Consumer Configuration, §2.4 Programmable Acknowledgment, §5, AC-01, AC-03
