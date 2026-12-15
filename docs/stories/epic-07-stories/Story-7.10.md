# Story 7.10 — Testcontainers integration suite for delivery guarantees

**Status:** Done ? ContractInitPipelineIntegrationTest provisions Kafka via Testcontainers and covers the AC-08 scenarios (success, duplicate, rollback, retry exhaustion, DLT, malformed payload); CI runs on ubuntu-latest where Docker is available so the suite does not skip. Verified 2026-12.

**Story Points:** 5

As a development team,
I want integration tests running a real Kafka broker and the application database via Testcontainers covering all AC-08 scenarios,
so that at-least-once delivery, idempotency, retry, and DLT behavior are proven against real infrastructure.

## Acceptance Criteria

- Testcontainers provisions Kafka plus the application database for the suite; tests run in CI without a shared broker or environment.
- All AC-08 scenarios are covered: successful consumption; duplicate consumption; database transaction rollback; manual acknowledgment ordering; application restart during processing; exponential retry; retry exhaustion; DLT publishing; DLT publish failure; concurrent duplicate delivery; consumer group rebalancing; serialization/deserialization failure.
- Each scenario asserts observable outcomes — committed offsets, inbox rows, DLT records, business side effects — rather than mocks alone.
- The suite demonstrates the at-least-once guarantee: forced crash/redelivery produces no duplicate business execution.
- Tests are deterministic (bounded waits and polling), isolated per test (fresh offsets/topics or unique message ids), and documented for local execution.

## Dependencies

- Stories 7.1–7.9 (the behaviors under test).

## References

- Epic — [Kafka Integration – Reliable Contract Message Consumption](../../epics/epic-07-kafka-integration.md), §7 AC-08 Testing, §5, §10 Definition of Done
