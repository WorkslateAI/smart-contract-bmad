package ai.generalcontracts.messaging.dataexchange.idempotency;

import ai.generalcontracts.messaging.dataexchange.model.ContractInitMessage;
import ai.generalcontracts.messaging.dataexchange.model.KafkaMessageMetadata;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class KafkaIdempotencyServiceTest {

    private final KafkaMessageInboxRepository repository = mock(KafkaMessageInboxRepository.class);
    private KafkaIdempotencyService service;

    private final ContractInitMessage message = new ContractInitMessage(
            UUID.randomUUID().toString(), "contract-1", "corr-1", "{}", 1);
    private final KafkaMessageMetadata metadata = new KafkaMessageMetadata(
            "contract-init", 0, 12L, Instant.now(), 1, "contract-init-group");

    @BeforeEach
    void setUp() {
        service = new KafkaIdempotencyService(repository);
    }

    @Test
    void claimPersistsInboxEntryWithBrokerCoordinatesAndHash() {
        assertThat(service.tryClaim(message, metadata, "contract-init-group")).isTrue();

        ArgumentCaptor<KafkaMessageInbox> captor = ArgumentCaptor.forClass(KafkaMessageInbox.class);
        verify(repository).insertNew(captor.capture());
        var entry = captor.getValue();
        assertThat(entry.getMessageId()).isEqualTo(message.messageId());
        assertThat(entry.getConsumerGroup()).isEqualTo("contract-init-group");
        assertThat(entry.getTopic()).isEqualTo("contract-init");
        assertThat(entry.getPartition()).isEqualTo(0);
        assertThat(entry.getOffset()).isEqualTo(12L);
        assertThat(entry.getStatus()).isEqualTo(InboxProcessingStatus.PROCESSING);
        assertThat(entry.getPayloadHash()).hasSize(64); // SHA-256 hex
    }

    @Test
    void completedDuplicateIsAcknowledgedWithoutProcessing() {
        doThrow(new DuplicateKeyException("dup")).when(repository).insertNew(any());
        var existing = new KafkaMessageInbox();
        existing.setStatus(InboxProcessingStatus.COMPLETED);
        when(repository.findByMessageId(message.messageId())).thenReturn(Optional.of(existing));

        assertThat(service.tryClaim(message, metadata, "contract-init-group")).isFalse();
    }

    @Test
    void unfinishedDuplicateIsReprocessed() {
        doThrow(new DuplicateKeyException("dup")).when(repository).insertNew(any());
        var existing = new KafkaMessageInbox();
        existing.setStatus(InboxProcessingStatus.FAILED);
        when(repository.findByMessageId(message.messageId())).thenReturn(Optional.of(existing));

        assertThat(service.tryClaim(message, metadata, "contract-init-group")).isTrue();
    }

    @Test
    void markCompletedDelegatesToRepository() {
        service.markCompleted("mid-1");
        verify(repository).markCompleted(eq("mid-1"), any(Instant.class));
    }

    @Test
    void markFailedDelegatesAndSwallowsPersistenceErrors() {
        service.markFailed("mid-1", 5, "boom");
        verify(repository).markFailed("mid-1", 5, "boom");

        doThrow(new RuntimeException("mongo down"))
                .when(repository).markFailed(anyString(), any(), anyString());
        service.markFailed("mid-2", 5, "boom"); // must not throw
        verify(repository).markFailed("mid-2", 5, "boom");
    }
}
