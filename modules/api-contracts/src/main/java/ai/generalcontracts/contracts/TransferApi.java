package ai.generalcontracts.contracts;

import ai.generalcontracts.contracts.dto.TransferRequest;
import ai.generalcontracts.contracts.dto.TransferResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

/**
 * Contract for the transfers API.
 * Base path: /api/transfers — the gateway facade mounted on this path is the
 * only public entry point. The implementation resolves the caller's
 * JwtAuthenticationToken; the contract mirrors that as an Authorization
 * header parameter.
 *
 * The underlying endpoints exist only when app.transfer.api.enabled=true;
 * when disabled the facade is absent and requests fall through to 403/404.
 */
@Tag(name = "Transfers", description = "Asset transfer and workflow management endpoints")
@SecurityRequirement(name = "bearerAuth")
@HttpExchange("/api/transfers")
public interface TransferApi {

    /** Create a transfer instruction — POST. */
    @Operation(summary = "Create a new transfer", description = "Creates and initiates a new asset transfer workflow")
    @ApiResponses({
        @ApiResponse(responseCode = "202", description = "Transfer instruction accepted"),
        @ApiResponse(responseCode = "400", description = "Invalid transfer request",
            content = @Content(mediaType = "application/problem+json",
                schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "401", description = "Authentication required",
            content = @Content(mediaType = "application/problem+json",
                schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "403", description = "Caller lacks the required entitlement",
            content = @Content(mediaType = "application/problem+json",
                schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "409", description = "Idempotency key was reused with different transfer data",
            content = @Content(mediaType = "application/problem+json",
                schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "503", description = "Transfer workflow start outcome is unknown",
            content = @Content(mediaType = "application/problem+json",
                schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PostExchange
    ResponseEntity<TransferResponse> create(
        @RequestBody TransferRequest request,
        @Parameter(description = "Bearer token for the authenticated principal", hidden = true)
        @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization
    );

    /** Look up a transfer by instruction ID — GET /{instructionId}. */
    @Operation(summary = "Get transfer by ID", description = "Retrieves transfer instruction details by instruction ID")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Transfer instruction found"),
        @ApiResponse(responseCode = "401", description = "Authentication required",
            content = @Content(mediaType = "application/problem+json",
                schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "403", description = "Caller lacks the required entitlement",
            content = @Content(mediaType = "application/problem+json",
                schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "404", description = "Transfer instruction not found",
            content = @Content(mediaType = "application/problem+json",
                schema = @Schema(implementation = ProblemDetail.class)))
    })
    @GetExchange("/{instructionId}")
    TransferResponse get(
        @PathVariable String instructionId,
        @Parameter(hidden = true)
        @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization
    );
}
