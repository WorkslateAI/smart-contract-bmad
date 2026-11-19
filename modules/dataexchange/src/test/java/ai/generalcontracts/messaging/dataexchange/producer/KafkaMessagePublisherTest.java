package ai.generalcontracts.messaging.dataexchange.producer;

import ai.generalcontracts.messaging.dataexchange.config.KafkaMessagingProperties;
import ai.generalcontracts.messaging.dataexchange.model.ContractInitMessage;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class KafkaMessagePublisherTest {

    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, ContractInitMessage> template =
            mock(KafkaTemplate.class);
    private final KafkaMessagingProperties properties = new KafkaMessagingProperties();
    private KafkaMessagePublisher publisher;

    @BeforeEach
    void setUp() {
        properties.getTopics().setContractInit("contract-init");
        publisher = new KafkaMessagePublisher(template, properties);
    }

    @Test
    void sendsKeyedRecordWithCorrelationAndSchemaHeaders() {
        when(template.send(any(ProducerRecord.class)))
                .thenReturn(new CompletableFuture<>());
        var message = new ContractInitMessage(
                UUID.randomUUID().toString(), "contract-9", "corr-9", "{}", 1);

        publisher.publish(message);

        ArgumentCaptor<ProducerRecord<String, ContractInitMessage>> captor =
                ArgumentCaptor.forClass(ProducerRecord.class);
        verify(template).send(captor.capture());
        var record = captor.getValue();
        assertThat(record.topic()).isEqualTo("contract-init");
        assertThat(record.key()).isEqualTo("contract-9");
        assertThat(record.value()).isEqualTo(message);

        var correlation = record.headers()
                .lastHeader(KafkaMessagePublisher.HEADER_CORRELATION_ID);
        assertThat(correlation).isNotNull();
        assertThat(new String(correlation.value(), StandardCharsets.UTF_8)).isEqualTo("corr-9");

        var schema = record.headers().lastHeader(KafkaMessagePublisher.HEADER_SCHEMA_VERSION);
        assertThat(schema).isNotNull();
        assertThat(new String(schema.value(), StandardCharsets.UTF_8)).isEqualTo("1");
    }
}
