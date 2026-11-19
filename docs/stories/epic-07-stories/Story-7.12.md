# Story 7.12 — End-to-end fault-tolerance verification

**Story Points:** 5

As a development team,
I want the consumer exercised end-to-end against a real broker through success, failure, restart, and recovery cycles,
so that the epic's at-least-once and idempotency guarantees are demonstrated rather than inferred.

## Acceptance Criteria

- A live run publishes `ContractInitMessage` records to `incoming.message.contracts.init` and verifies successful consumption, inbox completion, and business effect end-to-end.
- Failure drills are exercised and verified via offsets, inbox rows, and DLT contents: consumer kill-and-restart during processing, database unavailability (retries then success), and a malformed payload (immediate DLT routing).
- Duplicate delivery is forced — through redelivery or manual republish — and the second delivery produces no duplicate business effect.
- Concurrent consumer instances demonstrate partition-based parallel consumption with no lost or duplicated processing.
- Observability evidence (structured logs, metrics) is captured per drill; verification notes (commands, outcomes) are recorded in module documentation with no secrets in committed artifacts.
- The full automated suite — unit tests and the Story 7.10 Testcontainers suite — passes in CI alongside unchanged existing gates.

## Dependencies

- Stories 7.10 and 7.11 (test suite in place, refactor sweep landed).

## References

- Epic — [Kafka Integration – Reliable Contract Message Consumption](../../epics/epic-07-kafka-integration.md), §7 AC-07 Fault Tolerance, AC-08, §10 Definition of Done
