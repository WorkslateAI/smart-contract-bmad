package ai.generalcontracts.messaging.dataexchange.idempotency;

import com.mongodb.MongoWriteException;
import com.mongodb.client.result.UpdateResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.Optional;

import static org.springframework.data.domain.Sort.Direction.ASC;

/**
 * Mongo-backed inbox persistence. All deduplication goes through the unique index on
 * {@code messageId}; callers must treat {@link DuplicateKeyException} from
 * {@link #insertNew(KafkaMessageInbox)} as an "already claimed" signal.
 */
@Repository
public class KafkaMessageInboxRepository {

    private static final Logger log = LoggerFactory.getLogger(KafkaMessageInboxRepository.class);

    private final MongoTemplate mongoTemplate;

    public KafkaMessageInboxRepository(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    /** Declares the unique message_id index (idempotent — safe to call at startup). */
    public void ensureIndexes() {
        var ops = mongoTemplate.indexOps(KafkaMessageInbox.class);
        ops.createIndex(new Index().on("messageId", ASC).unique().named("uk_message_id"));
        ops.createIndex(new Index().on("status", ASC).named("ix_status"));
        ops.createIndex(new Index().on("receivedAt", ASC).named("ix_received_at"));
        log.debug("Kafka inbox indexes ensured");
    }

    /**
     * Atomically claims a message id. Throws {@link DuplicateKeyException} when the id was
     * already claimed (including a claim rolled back later by an aborted transaction — that
     * entry is physically gone, so redelivery re-claims cleanly).
     */
    public void insertNew(KafkaMessageInbox entry) {
        mongoTemplate.insert(entry);
    }

    public Optional<KafkaMessageInbox> findByMessageId(String messageId) {
        return Optional.ofNullable(
                mongoTemplate.findOne(
                        Query.query(Criteria.where("messageId").is(messageId)),
                        KafkaMessageInbox.class));
    }

    /** Marks the inbox entry completed; only transitions from non-terminal states. */
    public boolean markCompleted(String messageId, Instant processedAt) {
        UpdateResult result = mongoTemplate.updateFirst(
                Query.query(Criteria.where("messageId").is(messageId)
                        .and("status").ne(InboxProcessingStatus.COMPLETED)),
                new Update()
                        .set("status", InboxProcessingStatus.COMPLETED)
                        .set("processedAt", processedAt)
                        .unset("errorMessage"),
                KafkaMessageInbox.class);
        return result.getModifiedCount() > 0;
    }

    /**
     * Marks the inbox entry failed (dead-lettered). Returns false when the entry is
     * missing or already completed — a completed message is never downgraded.
     */
    public boolean markFailed(String messageId, Integer retryCount, String errorMessage) {
        Update update = new Update()
                .set("status", InboxProcessingStatus.FAILED)
                .set("processedAt", Instant.now());
        if (retryCount != null) {
            update.set("retryCount", retryCount);
        }
        if (StringUtils.hasText(errorMessage)) {
            update.set("errorMessage", errorMessage.length() > 512
                    ? errorMessage.substring(0, 512)
                    : errorMessage);
        }
        UpdateResult result = mongoTemplate.upsert(
                Query.query(Criteria.where("messageId").is(messageId)
                        .and("status").ne(InboxProcessingStatus.COMPLETED)),
                update,
                KafkaMessageInbox.class);
        return result.getModifiedCount() > 0 || result.getUpsertedId() != null;
    }

    public boolean isDuplicateKey(Throwable throwable) {
        Throwable t = throwable;
        while (t != null) {
            if (t instanceof DuplicateKeyException) {
                return true;
            }
            if (t instanceof MongoWriteException mwe
                    && mwe.getError() != null
                    && mwe.getError().getCode() == 11000) {
                return true;
            }
            t = t.getCause();
        }
        return false;
    }
}
