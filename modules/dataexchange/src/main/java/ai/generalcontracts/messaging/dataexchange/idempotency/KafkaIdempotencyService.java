package ai.generalcontracts.messaging.dataexchange.idempotency;

import ai.generalcontracts.messaging.dataexchange.model.ContractInitMessage;
import ai.generalcontracts.messaging.dataexchange.model.KafkaMessageMetadata;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;

/**
 * Idempotency guard for consumed contract initialization messages.
 *
 * <p>Semantics: {@link #tryClaim(ContractInitMessage, KafkaMessageMetadata, String)} inserts
 * an inbox entry inside the caller's transaction. The unique index on {@code messageId}
 * makes the claim atomic; a {@link DuplicateKeyException} means the message is being
 * redelivered. A redelivery whose entry is already {@link InboxProcessingStatus#COMPLETED}
 * is acknowledged without re-processing; a non-terminal entry (which can only exist if a
 * previous transaction was partially committed or the DB was restored) is re-processed.
 */
@Service
public class KafkaIdempotencyService {

    private static final Logger log = LoggerFactory.getLogger(KafkaIdempotencyService.class);

    private final KafkaMessageInboxRepository repository;

    public KafkaIdempotencyService(KafkaMessageInboxRepository repository) {
        this.repository = repository;
    }

    /** Idempotent index bootstrap; invoked once at startup. */
    public void initialize() {
        repository.ensureIndexes();
    }

    /**
     * Attempts to claim {@code message.messageId()} for processing.
     *
     * @return {@code true} when the caller must process the message; {@code false} when it
     *         is a redelivery of an already-completed message and must be acknowledged
     *         without processing.
     */
    public boolean tryClaim(ContractInitMessage message, KafkaMessageMetadata metadata, String groupId) {
        var entry = new KafkaMessageInbox();
        entry.setMessageId(message.messageId());
        entry.setConsumerGroup(groupId);
        entry.setTopic(metadata.topic());
        entry.setPartition(metadata.partition());
        entry.setOffset(metadata.offset());
        entry.setReceivedAt(metadata.receivedAt() != null ? metadata.receivedAt() : Instant.now());
        entry.setStatus(InboxProcessingStatus.PROCESSING);
        entry.setPayloadHash(payloadHash(message));

        try {
            repository.insertNew(entry);
            return true;
        } catch (DuplicateKeyException alreadyClaimed) {
            return handleClaimedDuplicate(message.messageId());
        }
    }

    private boolean handleClaimedDuplicate(String messageId) {
        Optional<KafkaMessageInbox> existing = repository.findByMessageId(messageId);
        if (existing.isPresent() && existing.get().getStatus() == InboxProcessingStatus.COMPLETED) {
            log.info("Duplicate contract-init message ignored event=message.duplicate messageId={}",
                    messageId);
            return false;
        }
        // Entry exists but was never completed (aborted/partial write or FAILED): re-process
        // so the message is not silently dropped. FAILED entries are also re-processed here
        // because a DLT'd message redelivered after ops replay should be given another try.
        log.info("Re-processing previously claimed but unfinished message event=message.reprocess "
                + "messageId={} priorStatus={}", messageId,
                existing.map(KafkaMessageInbox::getStatus).orElse(null));
        return true;
    }

    /** Marks a claimed message completed in the same transaction as the business write. */
    public void markCompleted(String messageId) {
        if (!repository.markCompleted(messageId, Instant.now())) {
            log.warn("Inbox entry for messageId={} could not be marked completed", messageId);
        }
    }

    /**
     * Marks a message failed after retries are exhausted. Called by the dead-letter handler
     * outside the processing transaction so the failure survives rollback.
     */
    public void markFailed(String messageId, Integer retryCount, String errorMessage) {
        try {
            repository.markFailed(messageId, retryCount, errorMessage);
        } catch (RuntimeException persistenceError) {
            // Never let inbox bookkeeping block DLT routing.
            log.warn("Could not record inbox failure for messageId={}: {}",
                    messageId, persistenceError.getMessage());
        }
    }

    private static String payloadHash(ContractInitMessage message) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest((message.payload() == null ? "" : message.payload())
                    .getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            return null; // SHA-256 is guaranteed by the JCA spec; unreachable.
        }
    }
}
