# Story 7.7 — Exponential retry and exception classification

**Status:** Done ? KafkaExceptionHandler implements exponential backoff retry with retryable/non-retryable classification; KafkaExceptionHandlerTest verifies the taxonomy. Verified 2026-12.

**Story Points:** 3

As a platform engineer,
I want `DefaultErrorHandler` with `ExponentialBackOff` and a configurable retryable/non-retryable exception classification,
so that transient failures retry predictably and permanent failures short-circuit to the dead-letter path.

## Acceptance Criteria

- `KafkaRetryConfig` and `KafkaRetryPolicy` configure `DefaultErrorHandler` with `ExponentialBackOff` — initial interval 1s, multiplier 2.0, maximum interval bounded (default 10s), maximum attempts configurable (default 3) — all externally configurable.
- Retryable exceptions (database connectivity failures, network timeouts, transient downstream/infrastructure failures) retry with backoff; non-retryable exceptions (invalid schema, malformed payloads, unsupported message types, permanent business validation failures) are classified to skip retry and route directly to the recoverer.
- Both classification lists are externally configurable with sensible defaults shipped in configuration.
- Every retry attempt is logged with attempt number, delay, and message identity; cumulative blocking stays below `max.poll.interval.ms`.
- The error handler and `MANUAL_IMMEDIATE` acknowledgment configuration are verified compatible — retries do not commit offsets early.
- Tests cover exponential delay progression, retry exhaustion routing to the recoverer, and immediate routing of non-retryable failures.

## Dependencies

- Stories 7.4 and 7.6 (consumer error path, exception taxonomy from processing).

## References

- Epic — [Kafka Integration – Reliable Contract Message Consumption](../../epics/epic-07-kafka-integration.md), §4 Retry Mechanism, §4.1 Retry Policy, §4.2 Error Handling Requirements, AC-05
