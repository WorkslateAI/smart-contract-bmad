package ai.generalcontracts.contracts;

import ai.generalcontracts.contracts.dto.AccessTokenRequest;
import ai.generalcontracts.contracts.dto.AccessTokenResponse;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

/**
 * Contract for the access-token API.
 * Base path: /api/auth — the gateway facade mounted on this path is the only
 * public entry point. Clients authenticate with HTTP Basic credentials
 * (RFC 6749 section 2.3.1); the issued JWT is signed RS256 by the
 * application's signing key and validates against the configured JWK Set URI.
 */
@Tag(name = "Authentication", description = "Access token issuance for application clients")
@SecurityRequirement(name = "basicAuth")
@HttpExchange("/api/auth")
public interface AccessTokenApi {

    /** Issue a signed access token — POST /getAccessToken. */
    @Operation(summary = "Get access token",
        description = "Issues an RS256-signed JWT for an authenticated client_credentials grant")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Token issued"),
        @ApiResponse(responseCode = "400", description = "Invalid grant type or unauthorized scope",
            content = @Content(mediaType = "application/problem+json",
                schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "401", description = "Client authentication failed",
            content = @Content(mediaType = "application/problem+json",
                schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PostExchange("/getAccessToken")
    AccessTokenResponse getAccessToken(
        @RequestBody AccessTokenRequest request,
        @Parameter(description = "HTTP Basic client credentials", hidden = true)
        @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization
    );
}
