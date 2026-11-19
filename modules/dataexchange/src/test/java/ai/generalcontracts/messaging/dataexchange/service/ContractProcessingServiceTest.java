package ai.generalcontracts.messaging.dataexchange.service;

import ai.generalcontracts.messaging.dataexchange.config.KafkaMessagingProperties;
import ai.generalcontracts.messaging.dataexchange.idempotency.KafkaIdempotencyService;
import ai.generalcontracts.messaging.dataexchange.model.ContractInitMessage;
import ai.generalcontracts.messaging.dataexchange.model.KafkaMessageMetadata;
import ai.generalcontracts.messaging.dataexchange.observability.KafkaMessagingMetrics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ContractProcessingServiceTest {

    private final KafkaIdempotencyService idempotency = mock(KafkaIdempotencyService.class);
    private final ContractInitializationHandler handler = mock(ContractInitializationHandler.class);
    private final KafkaMessagingMetrics metrics = mock(KafkaMessagingMetrics.class);
    private final KafkaMessagingProperties properties = new KafkaMessagingProperties();
    private ContractProcessingService service;

    private final ContractInitMessage message = new ContractInitMessage(
            UUID.randomUUID().toString(), "contract-1", "corr-1", "{}", 1);
    private final KafkaMessageMetadata metadata = new KafkaMessageMetadata(
            "contract-init", 0, 5L, Instant.now(), 1, "g");

    @BeforeEach
    void setUp() {
        properties.getConsumer().setGroupId("contract-init-group");
        service = new ContractProcessingService(idempotency, handler, metrics, properties);
    }

    @Test
    void claimThenBusinessThenCompletionInOrder() {
        when(idempotency.tryClaim(any(), any(), eq("contract-init-group"))).thenReturn(true);

        assertThat(service.process(message, metadata)).isTrue();

        var order = org.mockito.Mockito.inOrder(idempotency, handler);
        order.verify(idempotency).tryClaim(message, metadata, "contract-init-group");
        order.verify(handler).onContractInit(message, metadata);
        order.verify(idempotency).markCompleted(message.messageId());
        verify(metrics).onProcessed(metadata);
    }

    @Test
    void completedDuplicateSkipsBusinessWork() {
        when(idempotency.tryClaim(any(), any(), any())).thenReturn(false);

        assertThat(service.process(message, metadata)).isFalse();

        verify(handler, never()).onContractInit(any(), any());
        verify(idempotency, never()).markCompleted(any());
        verify(metrics).onDuplicate();
    }

    @Test
    void businessFailurePropagatesForRollbackAndRetry() {
        when(idempotency.tryClaim(any(), any(), any())).thenReturn(true);
        doThrow(new RuntimeException("mongo down")).when(handler).onContractInit(any(), any());

        assertThatThrownBy(() -> service.process(message, metadata))
                .hasMessageContaining("mongo down");

        verify(idempotency, never()).markCompleted(any());
    }
}
