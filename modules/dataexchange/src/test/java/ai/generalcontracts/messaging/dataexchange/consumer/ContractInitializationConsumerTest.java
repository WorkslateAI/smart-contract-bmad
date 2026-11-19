package ai.generalcontracts.messaging.dataexchange.consumer;

import ai.generalcontracts.messaging.dataexchange.config.KafkaMessagingProperties;
import ai.generalcontracts.messaging.dataexchange.error.InvalidContractMessageException;
import ai.generalcontracts.messaging.dataexchange.model.ContractInitMessage;
import ai.generalcontracts.messaging.dataexchange.observability.KafkaMessagingMetrics;
import ai.generalcontracts.messaging.dataexchange.service.ContractProcessingService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ContractInitializationConsumerTest {

    private final ContractProcessingService processing = mock(ContractProcessingService.class);
    private final Acknowledgment acknowledgment = mock(Acknowledgment.class);
    private ContractInitializationConsumer consumer;

    private final ContractInitMessage message = new ContractInitMessage(
            UUID.randomUUID().toString(), "contract-1", "corr-1", "{}", 1);

    @BeforeEach
    void setUp() {
        var props = new KafkaMessagingProperties();
        props.getConsumer().setGroupId("contract-init-group");
        consumer = new ContractInitializationConsumer(
                processing, new KafkaMessagingMetrics(new SimpleMeterRegistry()), props);
    }

    @Test
    void acknowledgesAfterSuccessfulProcessing() {
        when(processing.process(any(), any())).thenReturn(true);
        var record = new ConsumerRecord<>("contract-init", 0, 1L, "contract-1", message);

        consumer.onMessage(record, acknowledgment);

        verify(acknowledgment).acknowledge();
    }

    @Test
    void acknowledgesDuplicatesWithoutReprocessing() {
        when(processing.process(any(), any())).thenReturn(false);
        var record = new ConsumerRecord<>("contract-init", 0, 1L, "contract-1", message);

        consumer.onMessage(record, acknowledgment);

        verify(acknowledgment).acknowledge();
    }

    @Test
    void doesNotAcknowledgeOnProcessingFailure() {
        when(processing.process(any(), any())).thenThrow(new RuntimeException("db down"));
        var record = new ConsumerRecord<>("contract-init", 0, 1L, "contract-1", message);

        assertThatThrownBy(() -> consumer.onMessage(record, acknowledgment))
                .hasMessageContaining("db down");
        verify(acknowledgment, never()).acknowledge();
    }

    @Test
    void rejectsUndeserializableRecordAsNonRetryable() {
        var record = new ConsumerRecord<String, ContractInitMessage>(
                "contract-init", 0, 1L, "key", null);

        assertThatThrownBy(() -> consumer.onMessage(record, acknowledgment))
                .isInstanceOf(InvalidContractMessageException.class);
        verify(acknowledgment, never()).acknowledge();
    }
}
