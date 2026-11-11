package ai.generalcontracts.gateway.controller;

import ai.generalcontracts.contracts.AccessTokenApi;
import ai.generalcontracts.contracts.dto.AccessTokenRequest;
import ai.generalcontracts.contracts.dto.AccessTokenResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Facade for /api/auth — the contract-published entry point. The route is
 * permitAll in the security filter chain: authentication happens inside the
 * delegate against the configured client registry (HTTP Basic), not against
 * the bearer-token resource server.
 */
@RestController
public class AccessTokenFacade implements AccessTokenApi {

    private final AccessTokenApi accessTokenApi;

    public AccessTokenFacade(AccessTokenApi accessTokenApi) {
        this.accessTokenApi = accessTokenApi;
    }

    @Override
    @PostMapping("/getAccessToken")
    public AccessTokenResponse getAccessToken(
        @Valid @RequestBody AccessTokenRequest request,
        @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization
    ) {
        return accessTokenApi.getAccessToken(request, authorization);
    }
}
