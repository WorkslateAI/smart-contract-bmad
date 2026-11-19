package ai.generalcontracts.messaging.dataexchange.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/**
 * Provides the {@link MongoTransactionManager} the inbox/business transaction requires.
 * Registered only when the host application has not defined its own. Mongo transactions
 * need a replica set; a standalone server will fail fast at the first transactional
 * write, which is the desired fail-fast behavior.
 */
@Configuration(proxyBeanMethods = false)
@EnableTransactionManagement
public class KafkaPersistenceConfig {

    @Bean
    @ConditionalOnMissingBean
    public MongoTransactionManager mongoTransactionManager(MongoDatabaseFactory dbFactory) {
        return new MongoTransactionManager(dbFactory);
    }
}
