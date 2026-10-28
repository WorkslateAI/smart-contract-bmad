package ai.generalcontracts.contracts;

import ai.generalcontracts.contracts.dto.ChainStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

/**
 * Contract for the chain status API.
 * Base path: /api/chain (exposed under /gateway/api/chain by the facade).
 */
@Tag(name = "Chain Status", description = "Blockchain status and information endpoints")
@HttpExchange("/api/chain")
public interface ChainStatusApi {

    /** Retrieve current blockchain status — GET /status. */
    @Operation(summary = "Get blockchain status", description = "Retrieves current blockchain status information")
    @GetExchange("/status")
    ChainStatus status();
}
