package ai.generalcontracts.messaging.dataexchange.service;

import ai.generalcontracts.messaging.dataexchange.model.ContractInitMessage;
import ai.generalcontracts.messaging.dataexchange.model.ContractInitialization;
import ai.generalcontracts.messaging.dataexchange.model.KafkaMessageMetadata;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;

/**
 * Default business handler: persists the contract initialization document. Host
 * applications can replace this bean to plug in real domain processing while keeping
 * the inbox/retry/DLT machinery intact.
 *
 * <p>Registered by {@code DataexchangeMessagingAutoConfiguration} under
 * {@code @ConditionalOnMissingBean} — the condition is only reliable on
 * auto-configuration {@code @Bean} methods, not on component-scanned classes.
 */
public class DefaultContractInitializationHandler implements ContractInitializationHandler {

    private static final Logger log =
            LoggerFactory.getLogger(DefaultContractInitializationHandler.class);

    private final MongoTemplate mongoTemplate;

    public DefaultContractInitializationHandler(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    @Override
    public void onContractInit(ContractInitMessage message, KafkaMessageMetadata metadata) {
        mongoTemplate.save(new ContractInitialization(message, metadata));
        log.info("Contract initialized event=contract.initialized contractId={} messageId={} "
                        + "topic={} partition={} offset={}",
                message.contractId(), message.messageId(), metadata.topic(),
                metadata.partition(), metadata.offset());
    }
}
