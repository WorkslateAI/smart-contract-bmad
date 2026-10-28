package ai.generalcontracts.contracts.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/**
 * Mirrors ai.generalcontracts.startup.model.TransferResponse (modules/contracts).
 * The from(TransferInstruction) factory is intentionally dropped: it depends on
 * application internals that do not belong in the contract module.
 */
@Schema(description = "Transfer instruction details")
public record TransferResponse(
    String instructionId,
    String sourceWallet,
    String destinationWallet,
    String tokenIdentifier,
    String amount,
    long networkId,
    TransferStatus status,
    String reasonCode,
    String transactionHash,
    Instant createdAt,
    Instant updatedAt
) {
}
