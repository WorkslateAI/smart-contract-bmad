# modules/dataexchange — Kafka Contract-Init Messaging

Resilient Kafka data-exchange module for the contract initialization pipeline.
It provides an auto-configured producer/consumer pair with at-least-once delivery,
MongoDB inbox-based idempotency, exponential retry, and dead-letter recovery.

## Activation

The module ships a Spring Boot auto-configuration
(`DataexchangeMessagingAutoConfiguration`, registered in
`META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`).
It activates only when enabled explicitly:

```yaml
app:
  kafka:
    enabled: true
    bootstrap-servers: kafka:9092
    consumer:
      group-id: contract-init
```

The host application (`modules:contracts`) already depends on this module; nothing
else needs to be scanned — set `spring.kafka.enabled=true` to light it up.

## Delivery semantics

- **At-least-once** — offsets are committed via `Acknowledgment.acknowledge()`
  only *after* the MongoDB transaction (inbox + business write) commits.
  `MANUAL` ack mode in Spring Kafka 4 commits immediately when acknowledged.
- **Idempotency** — every message carries a unique `messageId`. A MongoDB inbox
  collection (`kafka_message_inbox`, unique index on `messageId`) claims each
  delivery; duplicates are acknowledged without re-processing.
- **Atomicity** — inbox claim, business handler, and inbox completion run inside
  one `MongoTransactionManager` transaction. **MongoDB must run as a replica set
  (or sharded cluster)** — transactions are unsupported on standalone `mongod`.

## Processing flow

1. `KafkaMessagePublisher` sends a keyed `ContractInitMessage` (key =
   `contractId`, headers carry `correlationId` + `schemaVersion`).
2. `ContractInitializationConsumer` (`@KafkaListener`, container factory
   `contractInitKafkaListenerContainerFactory`) receives the record.
3. `ContractProcessingService` (transactional):
   - claims the inbox entry (`PROCESSING`) — `DuplicateKeyException` ⇒ already
     `COMPLETED` ⇒ acknowledge, skip;
   - invokes `ContractInitializationHandler` (extension point — see below);
   - marks the inbox entry `COMPLETED` and commits.
4. On exception the transaction rolls back and the error propagates to the
   `DefaultErrorHandler`, which retries with exponential backoff
   (`initialIntervalMs`, `multiplier`, `maxIntervalMs`, `maxElapsedTimeMs`).
   `InvalidContractMessageException` is non-retryable.
5. After exhaustion `KafkaDeadLetterHandler` publishes the record to the
   configured DLT topic (preserving key, value and `kafka_deliveryAttempt`
   header) and upserts the inbox entry as `FAILED` with the error reason.

Deserialization failures are captured by `ErrorHandlingDeserializer` and surface
as null payloads → `InvalidContractMessageException` → straight to the DLT.

## Configuration reference (`spring.kafka.*`)

| Property | Default | Purpose |
|---|---|---|
| `enabled` | `false` | Master switch for the whole module |
| `bootstrap-servers` | `localhost:9092` | Comma-separated broker list |
| `topics.contract-init` | `contract-init` | Inbound topic (auto-provisioned) |
| `topics.contract-init-dlt` | `contract-init-dlt` | Dead-letter topic |
| `producer.acks` | `all` | Producer ack level |
| `producer.retries` | `5` | Producer send retries |
| `producer.compression-type` | `snappy` | Payload compression |
| `producer.enable-idempotence` | `true` | Idempotent producer |
| `producer.transactional-id-prefix` | `null` | Set to enable Kafka transactions |
| `consumer.group-id` | `contract-init` | Consumer group |
| `consumer.auto-offset-reset` | `earliest` | Offset reset policy |
| `consumer.isolation-level` | `read_committed` | Tx read isolation |
| `consumer.enable-auto-commit` | `false` | Must stay false (manual acks) |
| `consumer.max-poll-records` | `50` | Poll batch size |
| `consumer.concurrency` | `1` | Listener container threads |
| `retry.initial-interval-ms` | `1000` | First retry delay |
| `retry.multiplier` | `2.0` | Backoff multiplier |
| `retry.max-interval-ms` | `30000` | Backoff ceiling |
| `retry.max-elapsed-time-ms` | `120000` | Total retry budget |
| `retry.max-attempts` | `3` | Attempt cap |

All properties are validated at startup (`KafkaMessagingProperties`); invalid or
missing values fail fast.

## Extending

Implement `ContractInitializationHandler` as a Spring bean to plug in domain
logic. `DefaultContractInitializationHandler` persists a `ContractInitialization`
document and is used when no custom bean exists.

## Observability

- Metrics (Micrometer): `dataexchange.processed`, `dataexchange.duplicate`,
  `dataexchange.retry`, `dataexchange.dlt`, `dataexchange.dlt.publish.failure`,
  `dataexchange.processing.timer` (`KafkaMessagingMetrics`).
- Logs are structured `key=value` pairs with `event=...` names; `messageId`,
  `contractId` and `correlationId` propagate through MDC.

## Testing

```powershell
# Unit tests (no Docker needed)
.\gradlew.bat :modules:dataexchange:test

# Integration tests — requires a running Docker daemon.
# Spins up confluentinc/cp-kafka + mongo:7.0 (single-node replica set rs0,
# initiated via the driver) and verifies the full pipeline.
.\gradlew.bat :modules:dataexchange:integrationTest

# Full module build (unit tests only)
.\gradlew.bat :modules:dataexchange:build
```

`ContractInitPipelineIntegrationTest` covers: happy-path processing + offset
commit, redelivery dedup, transient failure → retry → success, retry exhaustion
→ DLT with metadata + `FAILED` inbox record, malformed payload → DLT, and
`kafka_deliveryAttempt` header capture on retries.

## Layout

```
ai.generalcontracts.messaging.dataexchange
├── config/        properties, topics, retry, persistence (MongoTransactionManager)
├── consumer/      KafkaListener + container/consumer factories
├── producer/      producer factory + publisher
├── idempotency/   inbox document, repository (MongoTemplate), idempotency service
├── service/       transactional processing + handler extension point + default handler
├── dlt/           dead-letter publishing recoverer
├── error/         exception taxonomy + classification
├── model/         message + metadata + domain documents
└── observability/ Micrometer metrics
```
