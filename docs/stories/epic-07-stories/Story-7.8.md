# Story 7.8 — Dead letter topic publishing and recovery

**Status:** Done ? KafkaDeadLetterHandler publishes to the DLT through the shared template with failure-context headers; KafkaDeadLetterHandlerTest verifies. Verified 2026-12.

**Story Points:** 3

As an operations engineer,
I want exhausted or non-retryable messages published to `incoming.message.contracts.init.dlt` with full diagnostic metadata,
so that failed messages are inspectable and replayable instead of lost.

## Acceptance Criteria

- `DeadLetterPublishingRecoverer` backed by the shared KafkaTemplate/`KafkaMessagePublisher` publishes to the configured DLT with `acks=all`; publish confirmation is required before recovery is considered complete.
- DLT records preserve the original message key and payload and carry headers for original topic, partition, offset, exception class, failure reason, and retry attempt count.
- A DLT publish failure does not result in silently acknowledging the original offset — the failure is surfaced and the message remains recoverable.
- Inbox rows for DLT-routed messages record the failure reason in `error_message` without blocking consumer progress.
- The DLT supports future replay and manual recovery workflows — documented re-drive guidance is included.
- Tests cover DLT routing after retry exhaustion, immediate routing of non-retryable failures, header/metadata preservation, and no source acknowledgment on DLT publish failure.

## Dependencies

- Stories 7.3 and 7.7 (shared producer, error handler recoverer hook).

## References

- Epic — [Kafka Integration – Reliable Contract Message Consumption](../../epics/epic-07-kafka-integration.md), §4.3 Dead Letter Topic, AC-06, §9 constraint 8
