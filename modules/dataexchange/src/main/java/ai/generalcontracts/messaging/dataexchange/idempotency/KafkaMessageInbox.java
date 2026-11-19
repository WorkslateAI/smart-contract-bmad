package ai.generalcontracts.messaging.dataexchange.idempotency;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * Deduplication record for the {@code kafka_message_inbox} collection.
 *
 * <p>{@code messageId} carries a unique index so concurrent or redelivered copies of the
 * same message are rejected atomically. Consumer-group and broker coordinates are stored
 * for observability and recovery diagnostics, but never for deduplication — the message
 * id alone is the identity.
 */
@Document(collection = "kafka_message_inbox")
public class KafkaMessageInbox {

    @Id
    private String id;

    @Indexed(unique = true)
    private String messageId;

    private String consumerGroup;
    private String topic;
    private Integer partition;
    private Long offset;
    private Instant receivedAt;
    private Instant processedAt;
    private InboxProcessingStatus status;
    private Integer retryCount;
    private String errorMessage;
    private String payloadHash;

    public KafkaMessageInbox() {
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getMessageId() {
        return messageId;
    }

    public void setMessageId(String messageId) {
        this.messageId = messageId;
    }

    public String getConsumerGroup() {
        return consumerGroup;
    }

    public void setConsumerGroup(String consumerGroup) {
        this.consumerGroup = consumerGroup;
    }

    public String getTopic() {
        return topic;
    }

    public void setTopic(String topic) {
        this.topic = topic;
    }

    public Integer getPartition() {
        return partition;
    }

    public void setPartition(Integer partition) {
        this.partition = partition;
    }

    public Long getOffset() {
        return offset;
    }

    public void setOffset(Long offset) {
        this.offset = offset;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }

    public void setReceivedAt(Instant receivedAt) {
        this.receivedAt = receivedAt;
    }

    public Instant getProcessedAt() {
        return processedAt;
    }

    public void setProcessedAt(Instant processedAt) {
        this.processedAt = processedAt;
    }

    public InboxProcessingStatus getStatus() {
        return status;
    }

    public void setStatus(InboxProcessingStatus status) {
        this.status = status;
    }

    public Integer getRetryCount() {
        return retryCount;
    }

    public void setRetryCount(Integer retryCount) {
        this.retryCount = retryCount;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public String getPayloadHash() {
        return payloadHash;
    }

    public void setPayloadHash(String payloadHash) {
        this.payloadHash = payloadHash;
    }
}
