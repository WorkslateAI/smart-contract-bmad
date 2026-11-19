package ai.generalcontracts.messaging.dataexchange.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * Business record written when a contract initialization message is processed. Stored in
 * the {@code contract_initializations} collection inside the same Mongo transaction as the
 * inbox claim, so business state and deduplication state stay consistent.
 */
@Document(collection = "contract_initializations")
public class ContractInitialization {

    @Id
    private String contractId;

    @Indexed(unique = true)
    private String messageId;

    private String correlationId;
    private String payload;
    private int schemaVersion;
    private String sourceTopic;
    private int sourcePartition;
    private long sourceOffset;
    private Instant createdAt;
    private ContractInitStatus status;

    public ContractInitialization() {
    }

    public ContractInitialization(ContractInitMessage message, KafkaMessageMetadata metadata) {
        this.contractId = message.contractId();
        this.messageId = message.messageId();
        this.correlationId = message.correlationId();
        this.payload = message.payload();
        this.schemaVersion = message.schemaVersion();
        this.sourceTopic = metadata.topic();
        this.sourcePartition = metadata.partition();
        this.sourceOffset = metadata.offset();
        this.createdAt = Instant.now();
        this.status = ContractInitStatus.INITIALIZED;
    }

    public String getContractId() {
        return contractId;
    }

    public void setContractId(String contractId) {
        this.contractId = contractId;
    }

    public String getMessageId() {
        return messageId;
    }

    public void setMessageId(String messageId) {
        this.messageId = messageId;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public void setCorrelationId(String correlationId) {
        this.correlationId = correlationId;
    }

    public String getPayload() {
        return payload;
    }

    public void setPayload(String payload) {
        this.payload = payload;
    }

    public int getSchemaVersion() {
        return schemaVersion;
    }

    public void setSchemaVersion(int schemaVersion) {
        this.schemaVersion = schemaVersion;
    }

    public String getSourceTopic() {
        return sourceTopic;
    }

    public void setSourceTopic(String sourceTopic) {
        this.sourceTopic = sourceTopic;
    }

    public int getSourcePartition() {
        return sourcePartition;
    }

    public void setSourcePartition(int sourcePartition) {
        this.sourcePartition = sourcePartition;
    }

    public long getSourceOffset() {
        return sourceOffset;
    }

    public void setSourceOffset(long sourceOffset) {
        this.sourceOffset = sourceOffset;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public ContractInitStatus getStatus() {
        return status;
    }

    public void setStatus(ContractInitStatus status) {
        this.status = status;
    }
}
