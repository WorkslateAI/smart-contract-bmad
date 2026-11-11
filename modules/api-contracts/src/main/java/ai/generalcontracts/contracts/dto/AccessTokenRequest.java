package ai.generalcontracts.contracts.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * Client-credentials token request. The client secret never appears here —
 * it travels in the Authorization: Basic header (RFC 6749 section 2.3.1).
 * {@code scope} is an optional space-delimited subset of the client's granted
 * scopes; absent means "all granted scopes".
 */
@Schema(description = "Client credentials grant request")
public record AccessTokenRequest(
    @NotBlank @Pattern(regexp = "^[A-Za-z0-9._-]{1,128}$")
    @Schema(description = "Registered client identifier", example = "application-client")
    String clientId,

    @NotBlank
    @Schema(description = "OAuth2 grant type; only client_credentials is supported",
        example = "client_credentials")
    String grantType,

    @Pattern(regexp = "^[A-Za-z0-9_.:-]+( [A-Za-z0-9_.:-]+)*$")
    @Schema(description = "Optional space-delimited scope subset",
        example = "ORDER_READ", nullable = true)
    String scope
) {
}
