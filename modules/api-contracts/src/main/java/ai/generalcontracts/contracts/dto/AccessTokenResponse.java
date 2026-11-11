package ai.generalcontracts.contracts.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * OAuth2 token response. Field names serialize as the spec-mandated
 * snake_case members.
 */
@Schema(description = "Issued access token")
public record AccessTokenResponse(
    @JsonProperty("access_token")
    @Schema(description = "Signed JWT access token")
    String accessToken,

    @JsonProperty("token_type")
    @Schema(description = "Token type; always Bearer", example = "Bearer")
    String tokenType,

    @JsonProperty("expires_in")
    @Schema(description = "Token lifetime in seconds", example = "259200")
    long expiresIn
) {
}
