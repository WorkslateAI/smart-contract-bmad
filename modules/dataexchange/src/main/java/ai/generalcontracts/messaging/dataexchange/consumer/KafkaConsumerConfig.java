package ai.generalcontracts.messaging.dataexchange.consumer;

import ai.generalcontracts.messaging.dataexchange.config.KafkaMessagingProperties;
import ai.generalcontracts.messaging.dataexchange.model.ContractInitMessage;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonDeserializer;

import java.util.HashMap;
import java.util.Map;

/**
 * Consumer infrastructure for contract initialization.
 *
 * <p>Offsets are only committed through explicit {@code Acknowledgment.acknowledge()}
 * calls after a successful database transaction — {@code MANUAL_IMMEDIATE} semantics via
 * {@link ContainerProperties.AckMode#MANUAL} (the immediate-committing manual mode in
 * Spring Kafka 4). Deserialization errors are wrapped by
 * {@link ErrorHandlingDeserializer} so a poison payload reaches the error handler as a
 * {@link org.springframework.kafka.support.serializer.DeserializationException} rather
 * than crashing the container thread.
 */
@Configuration(proxyBeanMethods = false)
public class KafkaConsumerConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaConsumerConfig.class);

    @Bean
    public ConsumerFactory<String, ContractInitMessage> contractInitConsumerFactory(
            KafkaMessagingProperties properties) {

        var consumer = properties.getConsumer();
        Map<String, Object> config = new HashMap<>();
        config.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG,
                String.join(",", properties.getBootstrapServers()));
        config.put(ConsumerConfig.GROUP_ID_CONFIG, consumer.getGroupId());
        config.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, consumer.getAutoOffsetReset());
        config.put(ConsumerConfig.ISOLATION_LEVEL_CONFIG, consumer.getIsolationLevel());
        config.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, consumer.isEnableAutoCommit());
        config.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, consumer.getMaxPollRecords());
        config.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        config.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ErrorHandlingDeserializer.class);
        config.put(ErrorHandlingDeserializer.VALUE_DESERIALIZER_CLASS,
                JacksonJsonDeserializer.class);
        config.put(JacksonJsonDeserializer.VALUE_DEFAULT_TYPE,
                ContractInitMessage.class.getName());
        config.put(JacksonJsonDeserializer.TRUSTED_PACKAGES,
                "ai.generalcontracts.messaging.dataexchange.model");

        log.info("Kafka consumer factory initialized event=consumer.config groupId={} "
                        + "isolation={} autoCommit={} maxPoll={}",
                consumer.getGroupId(), consumer.getIsolationLevel(),
                consumer.isEnableAutoCommit(), consumer.getMaxPollRecords());

        return new DefaultKafkaConsumerFactory<>(config);
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, ContractInitMessage>
            contractInitKafkaListenerContainerFactory(
                    ConsumerFactory<String, ContractInitMessage> contractInitConsumerFactory,
                    KafkaMessagingProperties properties,
                    DefaultErrorHandler kafkaErrorHandler) {

        var factory = new ConcurrentKafkaListenerContainerFactory<String, ContractInitMessage>();
        factory.setConsumerFactory(contractInitConsumerFactory);
        factory.setConcurrency(properties.getConsumer().getConcurrency());
        factory.setCommonErrorHandler(kafkaErrorHandler);

        // Container-level ack configuration: manual commits so the listener controls
        // exactly when the offset is committed — only after the DB transaction commits.
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.MANUAL);
        factory.getContainerProperties().setSyncCommits(false);

        return factory;
    }
}
