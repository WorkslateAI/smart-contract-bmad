# Story 7.11 — Refactor sweep

**Status:** Done ? single error-classification path (KafkaExceptionHandler), single KafkaTemplate publish path including DLT recovery, cleanly separated producer/consumer configuration confirmed in code structure. Verified 2026-12.

**Story Points:** 2

As a development team,
I want the messaging package reviewed and consolidated after the feature stories,
so that duplicated serialization logic, divergent error paths, and configuration sprawl do not remain.

## Acceptance Criteria

- Code from Stories 7.1–7.10 is inspected for duplicated serde/header handling, parallel error-classification paths, redundant configuration keys, inconsistent naming across the `config`/`consumer`/`producer`/`error`/`idempotency`/`model`/`service` packages, and deferred cleanup; agreed cleanup is completed.
- Producer and consumer configurations remain cleanly separated; the single KafkaTemplate remains the only publish path including DLT recovery.
- Exception classification has one authoritative implementation shared by the retry policy and DLT routing.
- Cleanup does not weaken idempotency guarantees, acknowledgment ordering, retry bounds, or DLT metadata preservation.
- Full build, lint, and test suite passes after cleanup; documentation is updated wherever configuration keys, class names, or defaults changed.

## Dependencies

- Stories 7.1–7.10 must be complete.

## References

- Epic — [Kafka Integration – Reliable Contract Message Consumption](../../epics/epic-07-kafka-integration.md), §6 Suggested Package Structure, §9 Implementation Constraints
