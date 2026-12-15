# Story 7.1 — Externalize Kafka configuration and provision topics

**Status:** Done ? KafkaConsumerConfig/KafkaConsumerConfiguration bind topics, consumer group, serializers, retry, and concurrency under externalized spring.kafka properties with independent producer/consumer binding; KafkaConsumerConfigurationTest verifies. Verified 2026-12.

**Story Points:** 3

As a platform engineer,
I want Kafka bootstrap servers, topics, consumer groups, serialization, and retry settings bound to externalized configuration with the contract-init topic and DLT provisioned,
so that messaging behavior is tunable per environment without code changes.

## Acceptance Criteria

- Topic names (`incoming.message.contracts.init`, `incoming.message.contracts.init.dlt`), consumer group (`contract-initialization-consumer-group`), bootstrap servers, serializers, retry policy values, listener concurrency, and offset-reset are bound under a dedicated `spring.kafka.*` configuration namespace; no Kafka setting is hardcoded.
- Producer and consumer configuration bind independently — changing the consumer group never affects producer settings and vice versa.
- Startup fails fast with a clear error when required properties (bootstrap servers, topic names) are missing or invalid.
- Topic provisioning — partitions, replication, retention — for the primary topic and DLT is documented and applied through deployment configuration; `auto-offset-reset` defaults to `latest` and remains externally overridable.
- Tests bind representative property sets and assert resolved values, including override behavior and missing-property failure.

## Dependencies

- None — foundation story for the epic.

## References

- Epic — [Kafka Integration – Reliable Contract Message Consumption](../../epics/epic-07-kafka-integration.md), §2.1 Topic Configuration, §2.2 Producer, §2.3 Consumer, §9 Implementation Constraints
