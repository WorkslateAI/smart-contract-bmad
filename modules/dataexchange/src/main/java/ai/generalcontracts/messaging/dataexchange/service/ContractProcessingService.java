package ai.generalcontracts.messaging.dataexchange.service;

import ai.generalcontracts.messaging.dataexchange.config.KafkaMessagingProperties;
import ai.generalcontracts.messaging.dataexchange.idempotency.KafkaIdempotencyService;
import ai.generalcontracts.messaging.dataexchange.model.ContractInitMessage;
import ai.generalcontracts.messaging.dataexchange.model.KafkaMessageMetadata;
import ai.generalcontracts.messaging.dataexchange.observability.KafkaMessagingMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Transactional processing pipeline for a single contract initialization record.
 *
 * <p>Inside one Mongo transaction the service (1) atomically claims the message id in the
 * inbox, (2) delegates business work to the {@link ContractInitializationHandler}, and
 * (3) marks the inbox entry completed. Any exception rolls back all three steps; the
 * Kafka offset is not acknowledged, so the broker redelivers and the whole pipeline runs
 * again — at-least-once processing with exactly-once business effect via the inbox.
 */
@Service
public class ContractProcessingService {

    private static final Logger log = LoggerFactory.getLogger(ContractProcessingService.class);

    private final KafkaIdempotencyService idempotencyService;
    private final ContractInitializationHandler handler;
    private final KafkaMessagingMetrics metrics;
    private final KafkaMessagingProperties properties;

    public ContractProcessingService(KafkaIdempotencyService idempotencyService,
                                     ContractInitializationHandler handler,
                                     KafkaMessagingMetrics metrics,
                                     KafkaMessagingProperties properties) {
        this.idempotencyService = idempotencyService;
        this.handler = handler;
        this.metrics = metrics;
        this.properties = properties;
    }

    /**
     * Processes the record inside a database transaction.
     *
     * @return {@code true} when business work was performed; {@code false} when the record
     *         was a completed duplicate that was acknowledged without processing.
     */
    @Transactional
    public boolean process(ContractInitMessage message, KafkaMessageMetadata metadata) {
        boolean claimed = idempotencyService.tryClaim(
                message, metadata, properties.getConsumer().getGroupId());
        if (!claimed) {
            metrics.onDuplicate();
            return false;
        }
        handler.onContractInit(message, metadata);
        idempotencyService.markCompleted(message.messageId());
        metrics.onProcessed(metadata);
        log.debug("Contract-init processing committed event=processing.committed messageId={} "
                + "contractId={}", message.messageId(), message.contractId());
        return true;
    }
}
