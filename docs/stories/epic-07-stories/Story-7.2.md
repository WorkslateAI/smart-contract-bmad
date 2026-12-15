# Story 7.2 — Contract initialization message model and serialization

**Status:** Done ? ContractInitMessage and KafkaMessageMetadata exist under the messaging model package with messageId; trusted-package JSON serde and validation covered by ContractInitMessageTest. Verified 2026-12.

**Story Points:** 3

As a messaging developer,
I want a `ContractInitMessage` payload model with explicit JSON serialization and a stable unique message identifier,
so that producers and consumers share a strict contract and every message carries an identity the inbox can deduplicate.

## Acceptance Criteria

- `ContractInitMessage` and `KafkaMessageMetadata` live under `ai.generalcontracts.messaging.dataexchange.model` and carry the fields required for contract initialization plus a unique `messageId` business identifier.
- Key serialization uses `StringSerializer`; value serialization uses Spring JSON serde with `spring.json.trusted.packages` restricted to application packages — payloads outside trusted packages are rejected.
- Schema and field validation reject malformed payloads and missing/blank message identifiers with a typed, non-retryable validation failure.
- The contract defines a business message key usable for partition affinity; the keying rule is documented.
- `KafkaMessageMetadata` captures topic, partition, offset, message key, and message id for downstream inbox and DLT metadata use.
- Unit tests cover serialization round-trips, trusted-package enforcement, rejection of missing or invalid fields, and metadata extraction.

## Dependencies

- Story 7.1 (externalized serialization/trusted-package configuration).

## References

- Epic — [Kafka Integration – Reliable Contract Message Consumption](../../epics/epic-07-kafka-integration.md), §2.2, §2.3, §3.1 (`message_id`), §6 Package Structure (model)
