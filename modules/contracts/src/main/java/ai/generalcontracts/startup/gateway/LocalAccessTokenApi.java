package ai.generalcontracts.startup.gateway;

import ai.generalcontracts.contracts.AccessTokenApi;
import ai.generalcontracts.contracts.dto.AccessTokenRequest;
import ai.generalcontracts.contracts.dto.AccessTokenResponse;
import ai.generalcontracts.startup.observability.SecurityAuditLogger;
import ai.generalcontracts.startup.service.AccessTokenService;
import org.springframework.stereotype.Component;
import org.springframework.web.ErrorResponseException;

/**
 * Backs the gateway AccessTokenApi with an in-process call to
 * {@link AccessTokenService} — the facade forwards the Basic Authorization
 * header and the grant request; the service owns authentication, scope
 * resolution, and signing. The route sits outside the bearer chain's audited
 * authorization managers, so issuance attempts are audited here instead —
 * decisions and correlation ids only, never credentials or tokens.
 */
@Component
public class LocalAccessTokenApi implements AccessTokenApi {

    private final AccessTokenService accessTokenService;
    private final SecurityAuditLogger auditLogger;

    public LocalAccessTokenApi(
            AccessTokenService accessTokenService,
            SecurityAuditLogger auditLogger) {
        this.accessTokenService = accessTokenService;
        this.auditLogger = auditLogger;
    }

    @Override
    public AccessTokenResponse getAccessToken(AccessTokenRequest request, String authorization) {
        try {
            AccessTokenResponse response = accessTokenService.issue(authorization, request);
            auditLogger.tokenIssuance(true);
            return response;
        } catch (ErrorResponseException e) {
            auditLogger.tokenIssuance(false);
            throw e;
        }
    }
}
