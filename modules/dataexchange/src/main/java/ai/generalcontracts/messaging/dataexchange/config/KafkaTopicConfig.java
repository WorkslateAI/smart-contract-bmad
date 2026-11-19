package ai.generalcontracts.messaging.dataexchange.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.config.TopicConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;

import java.util.Map;

/**
 * Declares the contract initialization topic and its dead-letter topic as
 * {@link NewTopic} beans. Topic creation is performed by Spring's {@link KafkaAdmin}
 * at startup; partition count and replication factor are configurable through
 * {@code spring.kafka.topics.*}.
 */
@Configuration(proxyBeanMethods = false)
public class KafkaTopicConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaTopicConfig.class);

    @Bean
    public KafkaAdmin kafkaAdmin(KafkaMessagingProperties properties) {
        var admin = new KafkaAdmin(Map.of(
                org.apache.kafka.clients.admin.AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG,
                String.join(",", properties.getBootstrapServers())));
        admin.setAutoCreate(true);
        admin.setFatalIfBrokerNotAvailable(false); // tolerate transient broker unavailability
        return admin;
    }

    @Bean
    public NewTopic contractInitTopic(KafkaMessagingProperties properties) {
        NewTopic topic = TopicBuilder.name(properties.getTopics().getContractInit())
                .partitions(properties.getTopics().getPartitions())
                .replicas(properties.getTopics().getReplicationFactor())
                .config(TopicConfig.RETENTION_MS_CONFIG, "604800000") // 7 days
                .config(TopicConfig.MIN_IN_SYNC_REPLICAS_CONFIG, "1")
                .build();
        log.info("Provisioned topic bean event=topic.provisioned name={} partitions={} replicas={}",
                topic.name(), topic.numPartitions(), topic.replicationFactor());
        return topic;
    }

    @Bean
    public NewTopic contractInitDltTopic(KafkaMessagingProperties properties) {
        NewTopic topic = TopicBuilder.name(properties.getTopics().getContractInitDlt())
                .partitions(properties.getTopics().getPartitions())
                .replicas(properties.getTopics().getReplicationFactor())
                .config(TopicConfig.RETENTION_MS_CONFIG, "1209600000") // 14 days — keep DLT longer
                .config(TopicConfig.MIN_IN_SYNC_REPLICAS_CONFIG, "1")
                .build();
        log.info("Provisioned DLT topic bean event=topic.provisioned name={} partitions={} replicas={}",
                topic.name(), topic.numPartitions(), topic.replicationFactor());
        return topic;
    }
}
