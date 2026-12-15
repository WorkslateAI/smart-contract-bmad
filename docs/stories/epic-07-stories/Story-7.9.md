# Story 7.9 — Structured logging and messaging metrics

**Status:** Done ? KafkaMessagingMetrics exposes consumption/retry/DLT metrics; structured correlation-context logging is wired through the consumer pipeline. Verified 2026-12.

**Story Points:** 3

As an operations engineer,
I want structured logging and metrics across the consume–process–acknowledge, retry, and DLT paths,
so that message flow, retries, and failures are diagnosable in production.

## Acceptance Criteria

- Structured logs carry correlation context — message id, message key, topic, partition, offset, consumer group, retry attempt — on every consume, process, retry, acknowledge, and DLT event; payloads and secrets are never logged.
- Metrics expose consumption rate, processing latency, retry attempt counts, DLT publish counts and failures, and consumer/acknowledgment lag indicators.
- Retry tracking from Story 7.7 and DLT events from Story 7.8 emit the metrics defined here; `KafkaExceptionHandler` centralizes structured error logging.
- Log field names and metric identifiers follow conventions already used in the service; no new observability framework is introduced.
- Tests verify log fields and correlation propagation, and metric emission on success, retry, and DLT paths.

## Dependencies

- Stories 7.4–7.8 (paths being instrumented).

## References

- Epic — [Kafka Integration – Reliable Contract Message Consumption](../../epics/epic-07-kafka-integration.md), §4.2 (structured logging, retry tracking), §8 Non-Functional Requirements (Observability), §10 Definition of Done
