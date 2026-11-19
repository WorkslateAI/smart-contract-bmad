package ai.generalcontracts.messaging.dataexchange.dlt;

import ai.generalcontracts.messaging.dataexchange.config.KafkaMessagingProperties;
import ai.generalcontracts.messaging.dataexchange.error.KafkaExceptionHandler;
import ai.generalcontracts.messaging.dataexchange.idempotency.KafkaIdempotencyService;
import ai.generalcontracts.messaging.dataexchange.model.ContractInitMessage;
import ai.generalcontracts.messaging.dataexchange.observability.KafkaMessagingMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.support.SendResult;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class KafkaDeadLetterHandlerTest {

    @SuppressWarnings("unchecked")
    private final KafkaOperations<String, ContractInitMessage> operations =
            mock(KafkaOperations.class);
    private final KafkaIdempotencyService idempotency = mock(KafkaIdempotencyService.class);
    @SuppressWarnings("unchecked")
    private final Consumer<String, ContractInitMessage> consumer = mock(Consumer.class);

    private KafkaDeadLetterHandler handler;
    private KafkaMessagingMetrics metrics;

    private final ContractInitMessage message = new ContractInitMessage(
            UUID.randomUUID().toString(), "contract-1", "corr-1", "{}", 1);

    @BeforeEach
    void setUp() {
        var props = new KafkaMessagingProperties();
        props.getTopics().setContractInit("contract-init");
        props.getTopics().setContractInitDlt("contract-init-dlt");
        props.getConsumer().setGroupId("contract-init-group");
        metrics = new KafkaMessagingMetrics(new SimpleMeterRegistry());
        handler = new KafkaDeadLetterHandler(operations, props, idempotency,
                new KafkaExceptionHandler(), metrics);
    }

    @Test
    void routesToConfiguredDltAndMarksInboxFailed() {
        var record = new ConsumerRecord<>("contract-init", 2, 9L, "contract-1", message);
        var send = new CompletableFuture<SendResult<String, ContractInitMessage>>();
        send.complete(null);
        when(operations.send(any(ProducerRecord.class))).thenReturn(send);

        handler.accept(record, consumer, new RuntimeException("exhausted"));

        ArgumentCaptor<ProducerRecord<String, ContractInitMessage>> captor =
                ArgumentCaptor.forClass(ProducerRecord.class);
        verify(operations).send(captor.capture());
        var out = captor.getValue();
        assertThat(out.topic()).isEqualTo("contract-init-dlt");
        assertThat(out.key()).isEqualTo("contract-1");
        assertThat(out.value()).isEqualTo(message);
        verify(idempotency).markFailed(eq(message.messageId()), any(), anyString());
    }

    @Test
    void preservesDeliveryAttemptHeaderOnDltRecord() {
        var record = new ConsumerRecord<>("contract-init", 0, 9L, "contract-1", message);
        record.headers().add(new RecordHeader("kafka_deliveryAttempt",
                "5".getBytes(StandardCharsets.UTF_8)));

        var send = new CompletableFuture<SendResult<String, ContractInitMessage>>();
        send.complete(null);
        when(operations.send(any(ProducerRecord.class))).thenReturn(send);

        handler.accept(record, consumer, new RuntimeException("exhausted"));

        ArgumentCaptor<ProducerRecord<String, ContractInitMessage>> captor =
                ArgumentCaptor.forClass(ProducerRecord.class);
        verify(operations).send(captor.capture());
        assertThat(new String(captor.getValue().headers()
                .lastHeader("kafka_deliveryAttempt").value(), StandardCharsets.UTF_8))
                .isEqualTo("5");
        verify(idempotency).markFailed(eq(message.messageId()), eq(5), anyString());
    }

    @Test
    void dltSendFailurePropagatesSoOffsetIsNotCommitted() {
        var record = new ConsumerRecord<>("contract-init", 0, 9L, "contract-1", message);
        var send = new CompletableFuture<SendResult<String, ContractInitMessage>>();
        send.completeExceptionally(new RuntimeException("broker unreachable"));
        when(operations.send(any(ProducerRecord.class))).thenReturn(send);

        assertThatThrownBy(() -> handler.accept(record, consumer,
                new RuntimeException("exhausted")))
                .isInstanceOf(RuntimeException.class);
    }
}
