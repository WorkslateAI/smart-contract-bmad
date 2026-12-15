# EPIC-07: Kafka Integration – Reliable Contract Message Consumption

## 1. Epic Overview

**Epic ID:** EPIC-07  
**Epic Name:** Kafka Integration – Contract Initialization Consumer  
**Priority:** High  
**Category:** Event-Driven Architecture / Messaging Infrastructure  
**Status:** Done - all 12 stories resolved: 11 evidence-verified complete (configuration, serde, idempotent production, manual acknowledgment, inbox idempotency, transactional processing, retry/DLT, metrics, Testcontainers pipeline integration) and Story 7.12 closed as descoped by owner decision 2026-12-15 (fault drills not required; retry/DLT unit tests and pipeline integration coverage stand). Final reconciliation 2026-12.
**Target Topic:** `incoming.message.contracts.init`  
**Consumer Group:** `contract-initialization-consumer-group`  
**Delivery Semantics:** At-Least-Once  
**Acknowledgment Mode:** MANUAL_IMMEDIATE  
**Producer Integration:** KafkaTemplate  
**Recovery Strategy:** Exponential Retry + Dead Letter Topic  
**Idempotency Strategy:** Database-Backed Inbox Pattern

### 1.1 Business Objective

Implement a resilient, scalable, and fault-tolerant Kafka consumer infrastructure to process incoming contract initialization messages from the `incoming.message.contracts.init` topic.

The implementation must guarantee at-least-once message delivery through programmable acknowledgment and offset commits, preventing premature message acknowledgment and ensuring failed messages remain eligible for reprocessing.

The solution must support:

- Configurable Kafka consumer groups.
- Explicit serialization and deserialization strategies.
- KafkaTemplate-based message publishing and DLT publishing.
- Manual acknowledgment and offset commits.
- Database-backed idempotent message processing.
- Configurable exponential retry policies.
- Dead Letter Topic routing.
- Structured error handling and observability.
- Horizontal scalability through Kafka partitions.

---

## 2. Architecture Requirements

### 2.1 Kafka Topic Configuration

**Primary Topic:**
`incoming.message.contracts.init`

**Consumer Group:**
`contract-initialization-consumer-group`

**DLT Topic:**
`incoming.message.contracts.init.dlt`

**Recommended Retry Configuration:**

| Configuration | Value |
|---|---|
| Consumer Group | contract-initialization-consumer-group |
| Auto Commit | false |
| Acknowledgment Mode | MANUAL_IMMEDIATE |
| Isolation Level | read_committed (if transactional producers are used) |
| Retry Strategy | Exponential Backoff |
| Initial Retry Interval | 1 second |
| Maximum Retry Interval | 30 seconds |
| Retry Multiplier | 2.0 |
| Maximum Retries | 5 |
| DLT Publishing | KafkaTemplate |
| Producer Acknowledgment | all |
| Producer Idempotence | true |
| Offset Reset | configurable, default latest |

All topic names, consumer groups, retry policies, serialization configurations, and concurrency settings must be externally configurable.

### 2.2 Producer Configuration – KafkaTemplate

Implement a centrally managed Kafka producer configuration using Spring Kafka.

Requirements:

1. Configure `KafkaTemplate<String, ContractInitMessage>`.
2. Configure producer bootstrap servers.
3. Configure StringSerializer for message keys.
4. Configure JSON serialization for message values.
5. Enable producer idempotence.
6. Set producer acknowledgment to `all`.
7. Configure appropriate delivery timeout, request timeout, and retries.
8. Configure compression and batching where appropriate.
9. Support configurable message keys for partition affinity.
10. Reuse KafkaTemplate for DLT publishing.

**Producer properties:**

```yaml
spring:
  kafka:
    producer:
      acks: all
      retries: 2147483647
      key-serializer: org.apache.kafka.common.serialization.StringSerializer
      value-serializer: org.springframework.kafka.support.serializer.JsonSerializer
      properties:
        enable.idempotence: true
        max.in.flight.requests.per.connection: 5
        compression.type: snappy
```

Producer idempotence protects against duplicate writes caused by producer retries within Kafka's supported producer session. It does not replace consumer-side business idempotency.

### 2.3 Consumer Configuration

Implement a dedicated Kafka consumer configuration.

Requirements:

1. Define a configurable consumer group.
2. Subscribe to `incoming.message.contracts.init`.
3. Configure StringDeserializer for message keys.
4. Configure JSON deserialization for contract initialization payloads.
5. Disable automatic offset commits.
6. Configure `ACK=ALL` acknowledgment.
7. Configure consumer concurrency.
8. Configure polling interval and maximum poll records.
9. Configure consumer session timeout and heartbeat.
10. Implement a configurable error handler.

**Consumer properties:**

```yaml
spring:
  kafka:
    consumer:
      group-id: contract-initialization-consumer-group
      enable-auto-commit: false
      auto-offset-reset: latest
      key-deserializer: org.apache.kafka.common.serialization.StringDeserializer
      value-deserializer: org.springframework.kafka.support.serializer.JsonDeserializer
      properties:
        spring.json.trusted.packages: "ai.generalcontracts.*"
        isolation.level: read_committed
    listener:
      ack-mode: manual_immediate
```

The consumer group must be configurable independently from the producer configuration.

### 2.4 Programmable Acknowledgment and Offset Commit

Implement explicit acknowledgment control through Spring Kafka's `Acknowledgment` interface.

The consumer must acknowledge messages only after:

1. The message has been successfully received.
2. The message has passed schema and validation checks.
3. The idempotency inbox has been checked.
4. Business processing has completed successfully.
5. The database transaction has committed successfully.

Example:

```java
@KafkaListener(
    topics = "${spring.kafka.topics.contract-init}",
    groupId = "${spring.kafka.consumer.group-id}"
)
public void consume(
    ConsumerRecord<String, ContractInitMessage> record,
    Acknowledgment acknowledgment
) {

    contractProcessingService.process(record);

    // Commit offset only after successful processing.
    acknowledgment.acknowledge();
}
```

**Critical requirements:**

- Never acknowledge a message before successful processing.
- Do not acknowledge messages when business processing fails.
- Do not acknowledge messages when database transactions fail.
- Allow failed messages to be retried.
- Ensure acknowledgment happens after the database transaction commits.
- Ensure listener container acknowledgment configuration is compatible with the chosen error handler.

Use `MANUAL_IMMEDIATE` with synchronous acknowledgment on the consumer thread.

Do not rely on Kafka producer acknowledgments as a substitute for consumer offset commits.

---

## 3. Idempotent Consumer – Database Inbox Pattern

Implement a persistent inbox mechanism to prevent duplicate business execution.

### 3.1 Inbox Database Structure

Create a database table:

`kafka_message_inbox`

| Column | Type | Description |
|---|---|---|
| id | UUID | Primary key |
| message_id | VARCHAR | Unique Kafka/business message identifier |
| topic | VARCHAR | Source topic |
| partition_id | INTEGER | Kafka partition |
| offset_id | BIGINT | Kafka offset |
| message_key | VARCHAR | Kafka message key |
| payload_hash | VARCHAR | Payload integrity reference |
| processing_status | VARCHAR | RECEIVED / PROCESSING / COMPLETED |
| received_at | TIMESTAMP | Message received timestamp |
| processed_at | TIMESTAMP | Successful processing timestamp |
| error_message | TEXT | Last processing error |

Add a unique database constraint on `message_id`.

### 3.2 Idempotency Processing Flow

1. Receive Kafka message.
2. Extract unique message identifier.
3. Attempt to insert message into the inbox.
4. If the message already exists with COMPLETED status:
   - Skip business processing.
   - Acknowledge the Kafka message.
5. If the message is new:
   - Execute business processing.
   - Persist business changes.
   - Mark inbox entry COMPLETED.
   - Commit database transaction.
   - Acknowledge Kafka message.
6. If processing fails:
   - Roll back business changes.
   - Keep the message eligible for retry.
   - Allow the Kafka error handler to manage recovery.

The inbox record and business changes must participate in the same database transaction.

Use database uniqueness constraints and atomic insert operations to handle concurrent duplicate deliveries safely.

---

## 4. Retry Mechanism – Exponential Backoff

Implement a configurable retry mechanism using Spring Kafka's `DefaultErrorHandler` and `ExponentialBackOff`.

### 4.1 Retry Policy

| Retry Attempt | Delay |
|---|---:|
| Initial Failure | 1 second |
| Retry 1 | 2 second |
| Retry 2 | 4 seconds |
| Retry 3 | 8 seconds |
| Exhausted | DLT |

Maximum retry interval: 10 seconds.

Maximum retry attempts: 3.

### 4.2 Error Handling Requirements

Implement:

- `DefaultErrorHandler`.
- `ExponentialBackOff`.
- `DeadLetterPublishingRecoverer`.
- KafkaTemplate-backed DLT publisher.
- Configurable retryable exceptions.
- Configurable non-retryable exceptions.
- Structured error logging.
- Retry attempt tracking.

Classify exceptions appropriately:

**Retryable:**
- Database connectivity failures.
- Temporary downstream service failures.
- Network timeouts.
- Transient infrastructure failures.

**Non-retryable:**
- Invalid message schema.
- Malformed payloads.
- Unsupported message types.
- Permanent business validation failures.

Non-retryable messages should be routed directly to DLT.

### 4.3 Dead Letter Topic

Create the DLT:

`incoming.message.contracts.init.dlt`

Use `DeadLetterPublishingRecoverer` backed by `KafkaTemplate`.

Requirements:

1. Preserve the original message key.
2. Preserve the original payload.
3. Preserve original topic, partition, and offset information through headers.
4. Include exception class and failure reason.
5. Include retry attempt metadata.
6. Publish DLT messages using producer acknowledgment `all`.
7. Verify DLT publishing success before considering recovery complete.
8. Prevent silent message loss if DLT publishing fails.

The DLT must support future replay and manual recovery workflows.

---

## 5. Transaction and Delivery Guarantees

The implementation must provide **at-least-once message delivery**, not claim end-to-end exactly-once processing.

### Required sequence

```text
Kafka Message Received
        |
        v
Extract Message ID
        |
        v
Check Database Inbox
        |
        +---- Already COMPLETED
        |          |
        |          v
        |     Acknowledge
        |
        v
Validate Message
        |
        v
Execute Business Processing
        |
        v
Commit Database Transaction
        |
        v
Acknowledge Kafka Offset
        |
        v
Processing Complete
```

### Failure Scenario

```text
Kafka Message Received
        |
        v
Business Processing
        |
        v
Processing Failed
        |
        v
Database Rollback
        |
        v
Exponential Retry
        |
        +---- Retry Successful
        |          |
        |          v
        |     Commit Database
        |          |
        |          v
        |     Acknowledge
        |
        +---- Retry Exhausted
                   |
                   v
                  DLT
```

### Important Delivery Guarantee

A crash can occur after the database commits but before Kafka acknowledges the offset.

In that scenario, Kafka redelivers the message.

The database inbox detects the completed message and prevents duplicate business execution.

This is the foundation of the at-least-once delivery and idempotent processing strategy.

---

## 6. Suggested Package Structure

```text
ai.generalcontracts.messaging.dataexchange
│
├── config
│   ├── KafkaProducerConfig.java
│   ├── KafkaConsumerConfig.java
│   ├── KafkaListenerConfig.java
│   ├── KafkaRetryConfig.java
│   └── KafkaTopicConfig.java
│
├── consumer
│   └── ContractInitializationConsumer.java
│
├── producer
│   └── KafkaMessagePublisher.java
│
├── error
│   ├── KafkaExceptionHandler.java
│   ├── KafkaRetryPolicy.java
│   └── KafkaDeadLetterHandler.java
│
├── idempotency
│   ├── KafkaMessageInbox.java
│   ├── KafkaMessageInboxRepository.java
│   ├── KafkaIdempotencyService.java
│   └── InboxProcessingStatus.java
│
├── model
│   ├── ContractInitMessage.java
│   └── KafkaMessageMetadata.java
│
└── service
    └── ContractProcessingService.java
```

---

## 7. Acceptance Criteria

### AC-01: Kafka Consumer Configuration
- Consumer subscribes to `incoming.message.contracts.init`.
- Consumer group is externally configurable.
- Key and value deserializers are explicitly configured.
- Automatic offset commits are disabled.
- Manual immediate acknowledgment is enabled.

### AC-02: Kafka Producer Configuration
- KafkaTemplate is configured.
- StringSerializer is used for keys.
- JSON serializer is used for values.
- Producer acknowledgment is set to `all`.
- Producer idempotence is enabled.

### AC-03: Manual Offset Management
- Kafka offsets are acknowledged programmatically.
- Acknowledgment occurs only after successful database commit.
- Failed processing does not result in premature acknowledgment.
- Consumer recovery behavior is verified.

### AC-04: Idempotent Consumer
- Inbox table is created.
- Unique message identifier is enforced.
- Duplicate messages are not processed twice.
- Business updates and inbox completion are transactionally consistent.

### AC-05: Exponential Retry
- Retry mechanism uses exponential backoff.
- Retry configuration is externally configurable.
- Retryable and non-retryable exceptions are classified.
- Retry attempts are logged and observable.

### AC-06: Dead Letter Topic
- DLT is configured.
- Failed messages are published through KafkaTemplate.
- Original message metadata is preserved.
- DLT publishing failures are handled without silently acknowledging the original message.

### AC-07: Fault Tolerance
- Application restart does not cause message loss.
- Database failures trigger retry.
- Consumer crashes result in redelivery where applicable.
- Duplicate deliveries do not cause duplicate business execution.
- DLT publishing failures do not silently discard messages.

### AC-08: Testing
Implement integration tests covering:

1. Successful message consumption.
2. Duplicate message consumption.
3. Database transaction rollback.
4. Manual acknowledgment.
5. Application restart during processing.
6. Retry with exponential backoff.
7. Retry exhaustion.
8. DLT publishing.
9. DLT publishing failure.
10. Concurrent duplicate message delivery.
11. Consumer group rebalancing.
12. Serialization and deserialization failures.

Use Testcontainers with Kafka and the application database for integration testing.

---

## 8. Non-Functional Requirements

| Category | Requirement |
|---|---|
| Reliability | At-least-once delivery |
| Consistency | Database-backed idempotency |
| Scalability | Multiple consumer instances |
| Security | TLS/SASL configurable |
| Observability | Structured logs and metrics |
| Maintainability | Centralized Kafka configuration |
| Resilience | Retry and DLT recovery |
| Configuration | Externalized application properties |
| Testing | Automated integration tests |

---

## 9. Implementation Constraints

1. Use the existing Spring Boot and Spring Kafka versions.
2. Avoid introducing unnecessary messaging abstractions.
3. Reuse KafkaTemplate for publishing and DLT recovery.
4. Keep producer and consumer configurations separated.
5. Use database transactions for business processing and inbox updates.
6. Never acknowledge messages before transaction completion.
7. Avoid blocking retry strategies that exceed `max.poll.interval.ms`.
8. Ensure DLT publishing is confirmed before successful recovery.
9. Do not introduce a claim of exactly-once business execution.
10. Follow existing application coding conventions and architectural boundaries.

---

## 10. Definition of Done

The epic is complete when:

- Kafka consumer group is operational.
- Contract initialization messages are consumed successfully.
- Producer and consumer serialization are configured.
- Manual acknowledgment and offset commits work as expected.
- Database-backed idempotency prevents duplicate business execution.
- Exponential retry is operational.
- DLT recovery is operational.
- Integration tests validate failure and recovery scenarios.
- Application metrics and structured logs are available.
- At-least-once delivery guarantees are demonstrated through failure testing.