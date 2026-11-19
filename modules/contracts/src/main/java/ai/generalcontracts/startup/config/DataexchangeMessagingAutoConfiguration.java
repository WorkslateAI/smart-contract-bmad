package ai.generalcontracts.startup.config;

import ai.generalcontracts.messaging.dataexchange.config.KafkaMessagingProperties;
import ai.generalcontracts.messaging.dataexchange.service.ContractInitializationHandler;
import ai.generalcontracts.messaging.dataexchange.service.DefaultContractInitializationHandler;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.data.mongodb.core.MongoTemplate;

/**
 * Auto-configuration entry point for the Kafka data-exchange feature.
 *
 * <p>When {@code spring.kafka.enabled=true} the whole
 * {@code ai.generalcontracts.messaging.dataexchange} package is component-scanned and
 * {@link KafkaMessagingProperties} is bound and validated — a missing mandatory value
 * fails the application startup immediately. When the flag is off (or absent), none of
 * the messaging beans are created.
 */
@AutoConfiguration
@ConditionalOnProperty(name = "spring.kafka.enabled", havingValue = "true")
@EnableConfigurationProperties(KafkaMessagingProperties.class)
@ComponentScan(basePackages = "ai.generalcontracts.messaging.dataexchange")
public class DataexchangeMessagingAutoConfiguration {

    /**
     * Fallback business handler; hosts override by declaring their own
     * {@link ContractInitializationHandler} bean.
     */
    @Bean
    @ConditionalOnMissingBean(ContractInitializationHandler.class)
    public ContractInitializationHandler contractInitializationHandler(MongoTemplate mongoTemplate) {
        return new DefaultContractInitializationHandler(mongoTemplate);
    }
}
