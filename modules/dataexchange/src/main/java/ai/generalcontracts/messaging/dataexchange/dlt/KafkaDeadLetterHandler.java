package ai.generalcontracts.messaging.dataexchange.dlt;

import ai.generalcontracts.messaging.dataexchange.config.KafkaMessagingProperties;
import ai.generalcontracts.messaging.dataexchange.error.KafkaExceptionHandler;
import ai.generalcontracts.messaging.dataexchange.idempotency.KafkaIdempotencyService;
import ai.generalcontracts.messaging.dataexchange.model.KafkaMessageMetadata;
import ai.generalcontracts.messaging.dataexchange.observability.KafkaMessagingMetrics;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.stereotype.Component;

/**
 * Recovery strategy once retries are exhausted: publishes the original record to the
 * configured dead-letter topic, then marks the inbox entry {@code FAILED} outside the
 * processing transaction.
 *
 * <p>Extends {@link DeadLetterPublishingRecoverer} so the broker round-trip semantics are
 * standard Spring Kafka; {@code setFailIfSendResultIsError(true)} keeps the offset
 * uncommitted when the DLT itself is unreachable, so the record is redelivered rather
 * than lost.
 */
@Component
public class KafkaDeadLetterHandler extends DeadLetterPublishingRecoverer {

    private static final Logger log = LoggerFactory.getLogger(KafkaDeadLetterHandler.class);

    private final KafkaMessagingProperties properties;
    private final KafkaIdempotencyService idempotencyService;
    private final KafkaExceptionHandler exceptionHandler;
    private final KafkaMessagingMetrics metrics;

    public KafkaDeadLetterHandler(KafkaOperations<String, ?> kafkaTemplate,
                                  KafkaMessagingProperties properties,
                                  KafkaIdempotencyService idempotencyService,
                                  KafkaExceptionHandler exceptionHandler,
                                  KafkaMessagingMetrics metrics) {
        super(kafkaTemplate,
                (record, ex) -> new org.apache.kafka.common.TopicPartition(
                        resolveDlt(properties, record), record.partition()));
        this.properties = properties;
        this.idempotencyService = idempotencyService;
        this.exceptionHandler = exceptionHandler;
        this.metrics = metrics;
        setFailIfSendResultIsError(true);
        // Retain a stable dead-letter key so DLT consumers can group by contract.
        setHeadersFunction((record, ex) -> record.headers());
    }

    private static String resolveDlt(KafkaMessagingProperties properties,
                                     ConsumerRecord<?, ?> record) {
        // Route the contract-init topic to its configured DLT; anything else keeps the
        // conventional "<topic>.dlt" suffix.
        String contractInit = properties.getTopics().getContractInit();
        return contractInit.equals(record.topic())
                ? properties.getTopics().getContractInitDlt()
                : record.topic() + ".dlt";
    }

    @Override
    public void accept(ConsumerRecord<?, ?> record, Consumer<?, ?> consumer,
                       Exception exception) {
        // Metadata + inbox bookkeeping run before the publish so diagnostics exist even
        // if the DLT send fails (the offset stays uncommitted in that case).
        String messageId = exceptionHandler.messageIdOf(record);
        Integer attempts = attemptOf(record);
        exceptionHandler.logDeadLetter(record, exception, attempts == null ? -1 : attempts);
        metrics.onDeadLettered(exception,
                KafkaMessageMetadata.from((ConsumerRecord<String, ?>) record,
                        properties.getConsumer().getGroupId()));
        if (messageId != null) {
            idempotencyService.markFailed(messageId, attempts, exception.getMessage());
        }
        try {
            super.accept(record, consumer, exception);
        } catch (RuntimeException publishFailure) {
            metrics.onDltPublishFailure(publishFailure);
            exceptionHandler.logDltPublishFailure(record, publishFailure);
            throw publishFailure; // propagate so the offset is not committed
        }
    }

    private static Integer attemptOf(ConsumerRecord<?, ?> record) {
        var header = record.headers()
                .lastHeader(KafkaMessageMetadata.DELIVERY_ATTEMPT_HEADER);
        if (header == null || header.value() == null) {
            return null;
        }
        try {
            return Integer.parseInt(new String(header.value(),
                    java.nio.charset.StandardCharsets.UTF_8));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
