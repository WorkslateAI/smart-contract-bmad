package ai.generalcontracts.messaging.dataexchange.error;

import ai.generalcontracts.messaging.dataexchange.model.KafkaMessageMetadata;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * Central exception taxonomy and structured logging for the messaging pipeline.
 *
 * <p>Classification rules:
 * <ul>
 *   <li>{@link InvalidContractMessageException} and deserialization failures are
 *       non-retryable — they route straight to the DLT.</li>
 *   <li>Everything else (database outages, transient broker errors, downstream service
 *       failures) is retryable and follows the exponential backoff policy.</li>
 * </ul>
 * Log events carry stable keys ({@code event=}, {@code messageId=}, {@code topic=},
 * {@code partition=}, {@code offset=}) and never include payload contents or secrets.
 */
@Component
public class KafkaExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(KafkaExceptionHandler.class);

    /** Returns true when the failure should be retried. */
    public boolean isRetryable(Throwable throwable) {
        Throwable root = unwrap(throwable);
        return !(root instanceof InvalidContractMessageException
                || root instanceof org.springframework.kafka.support.serializer.DeserializationException
                || root instanceof com.fasterxml.jackson.core.JsonProcessingException
                || root instanceof IllegalArgumentException);
    }

    /** Structured log for a failed delivery attempt that will be retried. */
    public void logRetryableFailure(ConsumerRecord<?, ?> record, Throwable throwable, int attempt) {
        withMdc(record, () ->
                log.warn("Retryable message processing failure event=message.retry attempt={} "
                                + "topic={} partition={} offset={} exception={}",
                        attempt, record.topic(), record.partition(), record.offset(),
                        throwable.getClass().getSimpleName()));
    }

    /** Structured log for a record being routed to the DLT. */
    public void logDeadLetter(ConsumerRecord<?, ?> record, Throwable throwable, int attempt) {
        withMdc(record, () ->
                log.error("Message exhausted retries, routing to DLT event=message.dlt "
                                + "attempt={} topic={} partition={} offset={} exception={} reason={}",
                        attempt, record.topic(), record.partition(), record.offset(),
                        throwable.getClass().getSimpleName(), sanitizedReason(throwable)));
    }

    /** Structured log when DLT publishing itself fails — record will be redelivered. */
    public void logDltPublishFailure(ConsumerRecord<?, ?> record, Throwable publishError) {
        withMdc(record, () ->
                log.error("DLT publish failed; offset will not be committed "
                                + "event=dlt.publish_failed topic={} partition={} offset={} exception={}",
                        record.topic(), record.partition(), record.offset(),
                        publishError.getClass().getSimpleName()));
    }

    /** Best-effort extraction of the messageId from the record value for log context. */
    public String messageIdOf(ConsumerRecord<?, ?> record) {
        Object value = record.value();
        if (value instanceof ai.generalcontracts.messaging.dataexchange.model.ContractInitMessage m) {
            return m.messageId();
        }
        Header header = record.headers().lastHeader("x-message-id");
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }

    private void withMdc(ConsumerRecord<?, ?> record, Runnable action) {
        String messageId = messageIdOf(record);
        if (messageId != null) {
            MDC.put("messageId", messageId);
        }
        MDC.put("kafkaOffset", String.valueOf(record.offset()));
        try {
            action.run();
        } finally {
            MDC.remove("messageId");
            MDC.remove("kafkaOffset");
        }
    }

    private static Throwable unwrap(Throwable throwable) {
        Throwable current = throwable;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current;
    }

    private static String sanitizedReason(Throwable throwable) {
        String message = throwable.getMessage();
        if (message == null) {
            return throwable.getClass().getSimpleName();
        }
        // Never log beyond 200 chars and strip control characters — defensive against
        // accidental secret/payload leakage through exception messages.
        String clean = message.replaceAll("[\\p{Cntrl}]", " ");
        return clean.length() > 200 ? clean.substring(0, 200) : clean;
    }
}
