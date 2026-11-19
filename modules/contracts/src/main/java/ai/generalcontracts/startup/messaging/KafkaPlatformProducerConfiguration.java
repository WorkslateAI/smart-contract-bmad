package ai.generalcontracts.startup.messaging;

import java.util.HashMap;
import java.util.Map;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;

/**
 * Producer infrastructure for the legacy platform-event messaging path
 * ({@code KafkaPlatformEventPublisher}, {@code KafkaScreeningRequestPublisher}).
 *
 * <p>Kept deliberately separate from {@code modules:dataexchange}'s
 * {@code contractInitKafkaTemplate}: that bean is typed
 * {@code KafkaTemplate<String, ContractInitMessage>} and cannot satisfy the
 * {@code KafkaTemplate<String, PlatformEvent>} / {@code KafkaTemplate<String,
 * ScreeningRequestMessage>} injection points used here.
 *
 * <p>The bean is declared {@code KafkaTemplate<?, ?>} — the same shape Spring
 * Boot's own auto-configured template used — so both legacy publishers resolve
 * to it while staying on their exact generic signatures. Serializers are pinned
 * to {@link StringSerializer} + {@link JacksonJsonSerializer}; everything else
 * comes from the shared {@code spring.kafka.*} properties.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "spring.kafka.messaging.enabled", havingValue = "true")
public class KafkaPlatformProducerConfiguration {

    @Bean
    public ProducerFactory<?, ?> platformEventProducerFactory(KafkaProperties properties) {
        Map<String, Object> config = new HashMap<>(properties.buildProducerProperties());
        config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JacksonJsonSerializer.class);
        return new DefaultKafkaProducerFactory<>(config);
    }

    @Bean
    public KafkaTemplate<?, ?> platformEventKafkaTemplate(
            ProducerFactory<?, ?> platformEventProducerFactory) {
        return new KafkaTemplate<>(platformEventProducerFactory);
    }
}
