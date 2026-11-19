package ai.generalcontracts.messaging.dataexchange.model;

import org.apache.kafka.clients.consumer.ConsumerRecord;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

/**
 * Kafka delivery metadata for a consumed record. Captured per record so the inbox and
 * observability layers retain topic/partition/offset/attempt context alongside the
 * message identity.
 */
public record KafkaMessageMetadata(
        String topic,
        int partition,
        long offset,
        Instant receivedAt,
        Integer deliveryAttempt,
        String consumerGroup) {

    public static final String DELIVERY_ATTEMPT_HEADER = "kafka_deliveryAttempt";

    public static KafkaMessageMetadata from(ConsumerRecord<String, ?> record, String consumerGroup) {
        Integer attempt = null;
        var attemptHeader = record.headers().lastHeader(DELIVERY_ATTEMPT_HEADER);
        if (attemptHeader != null && attemptHeader.value() != null) {
            try {
                attempt = Integer.parseInt(new String(attemptHeader.value(), StandardCharsets.UTF_8));
            } catch (NumberFormatException ignored) {
                // Leave attempt unknown rather than failing on a malformed header.
            }
        }
        Instant received = record.timestamp() > 0
                ? Instant.ofEpochMilli(record.timestamp())
                : Instant.now();
        return new KafkaMessageMetadata(
                record.topic(), record.partition(), record.offset(), received, attempt, consumerGroup);
    }

    /** Location identity used to attribute the record in logs and inbox documents. */
    public String location() {
        return topic + "-" + partition + "-" + offset;
    }
}
