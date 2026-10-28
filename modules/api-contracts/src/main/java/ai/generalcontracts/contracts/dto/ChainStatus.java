package ai.generalcontracts.contracts.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigInteger;

/**
 * Mirrors ai.generalcontracts.chain.ChainStatus (modules/chain-adapter).
 */
@Schema(description = "Current blockchain status")
public record ChainStatus(BigInteger chainId, BigInteger latestBlock) {
}
