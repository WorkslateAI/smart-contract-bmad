package ai.generalcontracts.messaging.dataexchange.model;

import ai.generalcontracts.messaging.dataexchange.error.InvalidContractMessageException;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

/**
 * Schema contract for messages consumed from the contract initialization topic.
 *
 * <p>{@code messageId} is the stable identity used for inbox idempotency. The record is
 * versioned through {@code schemaVersion}; unknown versions are rejected before any
 * business processing occurs.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ContractInitMessage(
        @JsonProperty("messageId") String messageId,
        @JsonProperty("contractId") String contractId,
        @JsonProperty("correlationId") String correlationId,
        @JsonProperty("payload") String payload,
        @JsonProperty("schemaVersion") int schemaVersion) {

    /** Highest schema version this consumer understands. */
    public static final int SUPPORTED_SCHEMA_VERSION = 1;

    public ContractInitMessage {
        if (messageId == null || messageId.isBlank()) {
            throw new InvalidContractMessageException("messageId must not be blank");
        }
        try {
            UUID.fromString(messageId);
        } catch (IllegalArgumentException e) {
            throw new InvalidContractMessageException("messageId must be a UUID: " + messageId, e);
        }
        if (contractId == null || contractId.isBlank()) {
            throw new InvalidContractMessageException("contractId must not be blank");
        }
        if (correlationId == null || correlationId.isBlank()) {
            throw new InvalidContractMessageException("correlationId must not be blank");
        }
        if (schemaVersion <= 0 || schemaVersion > SUPPORTED_SCHEMA_VERSION) {
            throw new InvalidContractMessageException(
                    "Unsupported schemaVersion " + schemaVersion
                            + " (supported: 1.." + SUPPORTED_SCHEMA_VERSION + ")");
        }
    }
}
