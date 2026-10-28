package ai.generalcontracts.contracts;

import ai.generalcontracts.contracts.dto.TransferRequest;
import ai.generalcontracts.contracts.dto.TransferResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

/**
 * Contract for the transfers API.
 * Base path: /api/transfers (exposed under /gateway/api/transfers by the
 * facade). The implementation resolves the caller's JwtAuthenticationToken;
 * the contract mirrors that as an Authorization header parameter.
 *
 * The underlying endpoints exist only when app.transfer.api.enabled=true;
 * when disabled the facade is absent and requests fall through to 403/404.
 */
@Tag(name = "Transfers", description = "Asset transfer and workflow management endpoints")
@HttpExchange("/api/transfers")
public interface TransferApi {

    /** Create a transfer instruction — POST. */
    @Operation(summary = "Create a new transfer", description = "Creates and initiates a new asset transfer workflow")
    @PostExchange
    ResponseEntity<TransferResponse> create(
        @RequestBody TransferRequest request,
        @Parameter(description = "Bearer token for the authenticated principal", hidden = true)
        @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization
    );

    /** Look up a transfer by instruction ID — GET /{instructionId}. */
    @Operation(summary = "Get transfer by ID", description = "Retrieves transfer instruction details by instruction ID")
    @GetExchange("/{instructionId}")
    TransferResponse get(
        @PathVariable String instructionId,
        @Parameter(hidden = true)
        @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization
    );
}
