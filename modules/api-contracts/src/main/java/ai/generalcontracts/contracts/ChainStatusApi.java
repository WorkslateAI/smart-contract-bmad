package ai.generalcontracts.contracts;

import ai.generalcontracts.contracts.dto.ChainStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ProblemDetail;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

/**
 * Contract for the chain status API.
 * Base path: /api/chain — the gateway facade mounted on this path is the
 * only public entry point.
 */
@Tag(name = "Chain Status", description = "Blockchain status and information endpoints")
@SecurityRequirement(name = "bearerAuth")
@HttpExchange("/api/chain")
public interface ChainStatusApi {

    /** Retrieve current blockchain status — GET /status. */
    @Operation(summary = "Get blockchain status", description = "Retrieves current blockchain status information")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Current blockchain status"),
        @ApiResponse(responseCode = "401", description = "Authentication required",
            content = @Content(mediaType = "application/problem+json",
                schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "403", description = "Caller lacks SCOPE_CHAIN_STATUS_READ",
            content = @Content(mediaType = "application/problem+json",
                schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "502", description = "The configured EVM RPC endpoint is unreachable",
            content = @Content(mediaType = "application/problem+json",
                schema = @Schema(implementation = ProblemDetail.class)))
    })
    @GetExchange("/status")
    ChainStatus status();
}
