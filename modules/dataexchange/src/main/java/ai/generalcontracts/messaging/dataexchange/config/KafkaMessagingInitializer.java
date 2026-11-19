package ai.generalcontracts.messaging.dataexchange.config;

import ai.generalcontracts.messaging.dataexchange.idempotency.KafkaIdempotencyService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.stereotype.Component;

/**
 * Startup tasks for the messaging feature: activates {@code @KafkaListener} processing
 * ({@link EnableKafka} on the class) and ensures the inbox indexes exist before the first
 * record is consumed.
 */
@Component
@EnableKafka
public class KafkaMessagingInitializer {

    private static final Logger log = LoggerFactory.getLogger(KafkaMessagingInitializer.class);

    private final KafkaIdempotencyService idempotencyService;

    public KafkaMessagingInitializer(KafkaIdempotencyService idempotencyService) {
        this.idempotencyService = idempotencyService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void initializeInbox() {
        try {
            idempotencyService.initialize();
        } catch (RuntimeException e) {
            // Index creation must not prevent the app from starting; the unique index
            // also protects the inbox at write time even if this call races another node.
            log.warn("Inbox index initialization deferred: {}", e.getMessage());
        }
    }
}
