package ai.generalcontracts.messaging.dataexchange.consumer;

import ai.generalcontracts.messaging.dataexchange.config.KafkaMessagingProperties;
import ai.generalcontracts.messaging.dataexchange.model.ContractInitMessage;
import ai.generalcontracts.messaging.dataexchange.model.KafkaMessageMetadata;
import ai.generalcontracts.messaging.dataexchange.observability.KafkaMessagingMetrics;
import ai.generalcontracts.messaging.dataexchange.service.ContractProcessingService;
import io.micrometer.core.instrument.Timer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Kafka listener for the contract initialization topic.
 *
 * <p>Semantics: the record is validated during deserialization; the listener hands it to
 * {@link ContractProcessingService} (inbox claim + business work + completion inside one
 * transaction) and only acknowledges the offset after that call returns — at-least-once
 * delivery. Any exception propagates to the container's {@code DefaultErrorHandler},
 * which retries with exponential backoff and finally routes to the DLT.
 */
@Component
public class ContractInitializationConsumer {

    private static final Logger log =
            LoggerFactory.getLogger(ContractInitializationConsumer.class);

    private final ContractProcessingService processingService;
    private final KafkaMessagingMetrics metrics;
    private final KafkaMessagingProperties properties;

    public ContractInitializationConsumer(ContractProcessingService processingService,
                                          KafkaMessagingMetrics metrics,
                                          KafkaMessagingProperties properties) {
        this.processingService = processingService;
        this.metrics = metrics;
        this.properties = properties;
    }

    @KafkaListener(
            topics = "${spring.kafka.topics.contract-init}",
            groupId = "${spring.kafka.consumer.group-id}",
            containerFactory = "contractInitKafkaListenerContainerFactory")
    public void onMessage(ConsumerRecord<String, ContractInitMessage> record,
                          Acknowledgment acknowledgment) {
        var message = record.value();
        if (message == null) {
            // ErrorHandlingDeserializer captured a deserialization failure in headers;
            // the payload can never become valid, so route straight to the DLT.
            throw new ai.generalcontracts.messaging.dataexchange.error
                    .InvalidContractMessageException(
                    "Record failed deserialization at topic=%s partition=%d offset=%d"
                            .formatted(record.topic(), record.partition(), record.offset()));
        }
        var metadata = KafkaMessageMetadata.from(record, properties.getConsumer().getGroupId());

        MDC.put("messageId", message.messageId());
        MDC.put("correlationId", message.correlationId());
        MDC.put("contractId", message.contractId());
        Timer.Sample timer = metrics.startProcessingTimer();
        try {
            log.info("Received contract-init message event=message.received topic={} partition={} "
                            + "offset={} messageId={} contractId={}",
                    record.topic(), record.partition(), record.offset(),
                    message.messageId(), message.contractId());

            boolean processed = processingService.process(message, metadata);
            metrics.stopProcessingTimer(timer, true);
            acknowledgment.acknowledge();

            if (!processed) {
                log.info("Acknowledged duplicate without processing event=message.duplicate_ack "
                        + "messageId={}", message.messageId());
            }
        } catch (RuntimeException ex) {
            metrics.stopProcessingTimer(timer, false);
            // No acknowledgment — offset stays uncommitted; the error handler decides
            // between exponential retry and DLT.
            throw ex;
        } finally {
            MDC.remove("messageId");
            MDC.remove("correlationId");
            MDC.remove("contractId");
        }
    }
}
