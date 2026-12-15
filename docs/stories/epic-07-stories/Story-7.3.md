# Story 7.3 — Configure the shared KafkaTemplate producer

**Status:** Done ? KafkaMessagePublisher/KafkaTemplate configuration implements idempotent producer settings (acks=all, enable.idempotence) with typed publish failures; KafkaMessagePublisherTest verifies. Verified 2026-12.

**Story Points:** 3

As a messaging developer,
I want a centrally managed `KafkaTemplate<String, ContractInitMessage>` with idempotent, fully acknowledged produces,
so that application code and the dead-letter recoverer publish reliably through one configuration.

## Acceptance Criteria

- `KafkaProducerConfig` builds `KafkaTemplate<String, ContractInitMessage>` with `StringSerializer` keys, JSON values, `acks=all`, `enable.idempotence=true`, `max.in.flight.requests.per.connection=5`, and snappy compression — all bound to externalized properties.
- Delivery timeout, request timeout, and producer retries are configurable; publish failures surface as observable, typed errors rather than silent drops.
- `KafkaMessagePublisher` exposes a send API that accepts a caller-specified message key for partition affinity and reports send results asynchronously.
- The same KafkaTemplate is the only producer path — the DLT recoverer in Story 7.8 reuses it; no second producer configuration is introduced.
- Tests cover successful publish, key-based partition selection, and producer failure surfacing.

## Dependencies

- Stories 7.1 and 7.2 (configuration binding and message model).

## References

- Epic — [Kafka Integration – Reliable Contract Message Consumption](../../epics/epic-07-kafka-integration.md), §2.2 Producer Configuration, §4.3 (template reuse), AC-02, §9 constraint 3
