package ai.generalcontracts.messaging.dataexchange.producer;

import ai.generalcontracts.messaging.dataexchange.config.KafkaMessagingProperties;
import ai.generalcontracts.messaging.dataexchange.model.ContractInitMessage;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;

import java.util.HashMap;
import java.util.Map;

/**
 * Producer infrastructure for the contract initialization topic. All broker-facing
 * settings come from {@code spring.kafka.*} — the shared {@code spring.kafka.*} namespace is
 * intentionally not used so this module stays self-contained.
 *
 * <p>Defaults: {@code acks=all}, idempotence on, bounded in-flight requests, snappy
 * compression, and a bounded retry budget — giving at-least-once, ordered delivery.
 */
@Configuration(proxyBeanMethods = false)
public class KafkaProducerConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaProducerConfig.class);

    @Bean
    public ProducerFactory<String, ContractInitMessage> contractInitProducerFactory(
            KafkaMessagingProperties properties) {

        var producer = properties.getProducer();
        Map<String, Object> config = new HashMap<>();
        config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG,
                String.join(",", properties.getBootstrapServers()));
        config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JacksonJsonSerializer.class);
        config.put(ProducerConfig.ACKS_CONFIG, producer.getAcks());
        config.put(ProducerConfig.RETRIES_CONFIG, producer.getRetries());
        config.put(ProducerConfig.MAX_IN_FLIGHT_REQUESTS_PER_CONNECTION,
                (int) producer.getMaxInFlightRequestsPerConnection());
        config.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, producer.isEnableIdempotence());
        config.put(ProducerConfig.COMPRESSION_TYPE_CONFIG, producer.getCompressionType());
        // Keep ordering tight for idempotent producers.
        config.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 120_000);
        config.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, 30_000);

        if (producer.getTransactionalIdPrefix() != null
                && !producer.getTransactionalIdPrefix().isBlank()) {
            config.put(ProducerConfig.TRANSACTIONAL_ID_CONFIG, producer.getTransactionalIdPrefix());
            log.info("Kafka producer configured with transactions prefix={}",
                    producer.getTransactionalIdPrefix());
        }

        log.info("Kafka producer factory initialized event=producer.config acks={} idempotence={} "
                        + "compression={} maxInFlight={} retries={}",
                producer.getAcks(), producer.isEnableIdempotence(), producer.getCompressionType(),
                producer.getMaxInFlightRequestsPerConnection(), producer.getRetries());

        var factory = new DefaultKafkaProducerFactory<String, ContractInitMessage>(config);
        if (producer.getTransactionalIdPrefix() != null
                && !producer.getTransactionalIdPrefix().isBlank()) {
            factory.setTransactionIdPrefix(producer.getTransactionalIdPrefix());
        }
        return factory;
    }

    @Bean
    @Primary
    public KafkaTemplate<String, ContractInitMessage> contractInitKafkaTemplate(
            ProducerFactory<String, ContractInitMessage> contractInitProducerFactory) {
        return new KafkaTemplate<>(contractInitProducerFactory);
    }
}
