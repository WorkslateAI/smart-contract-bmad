package ai.generalcontracts.messaging.dataexchange.producer;

import ai.generalcontracts.messaging.dataexchange.config.KafkaMessagingProperties;
import ai.generalcontracts.messaging.dataexchange.model.ContractInitMessage;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;

/**
 * Publisher for contract initialization messages.
 *
 * <p>Sends are keyed by {@code contractId} so all messages for one contract land on the
 * same partition and stay ordered. Correlation headers are propagated from MDC when
 * present so traces survive the broker hop.
 */
@Component
public class KafkaMessagePublisher {

    public static final String HEADER_CORRELATION_ID = "x-correlation-id";
    public static final String HEADER_SCHEMA_VERSION = "x-schema-version";

    private static final Logger log = LoggerFactory.getLogger(KafkaMessagePublisher.class);

    private final KafkaTemplate<String, ContractInitMessage> kafkaTemplate;
    private final KafkaMessagingProperties properties;

    public KafkaMessagePublisher(KafkaTemplate<String, ContractInitMessage> kafkaTemplate,
                                 KafkaMessagingProperties properties) {
        this.kafkaTemplate = kafkaTemplate;
        this.properties = properties;
    }

    /** Publishes to the configured contract-init topic. */
    public CompletableFuture<SendResult<String, ContractInitMessage>> publish(
            ContractInitMessage message) {
        return publish(properties.getTopics().getContractInit(), message);
    }

    public CompletableFuture<SendResult<String, ContractInitMessage>> publish(
            String topic, ContractInitMessage message) {

        var record = new ProducerRecord<String, ContractInitMessage>(
                topic, null, null, message.contractId(), message);
        record.headers().add(new RecordHeader(HEADER_SCHEMA_VERSION,
                String.valueOf(message.schemaVersion()).getBytes(StandardCharsets.UTF_8)));
        String correlation = message.correlationId() != null
                ? message.correlationId()
                : MDC.get("correlationId");
        if (correlation != null && !correlation.isBlank()) {
            record.headers().add(new RecordHeader(HEADER_CORRELATION_ID,
                    correlation.getBytes(StandardCharsets.UTF_8)));
        }

        CompletableFuture<SendResult<String, ContractInitMessage>> future =
                kafkaTemplate.send(record);
        future.whenComplete((result, error) -> {
            if (error != null) {
                log.error("Kafka publish failed event=producer.send_failed topic={} "
                                + "contractId={} messageId={}",
                        topic, message.contractId(), message.messageId(), error);
            } else {
                var metadata = result.getRecordMetadata();
                log.debug("Kafka publish succeeded event=producer.sent topic={} partition={} "
                                + "offset={} contractId={} messageId={}",
                        metadata.topic(), metadata.partition(), metadata.offset(),
                        message.contractId(), message.messageId());
            }
        });
        return future;
    }
}
