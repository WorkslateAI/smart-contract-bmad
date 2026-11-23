package ai.generalcontracts.startup.service;

import ai.generalcontracts.contracts.dto.AccessTokenRequest;
import ai.generalcontracts.contracts.dto.AccessTokenResponse;
import ai.generalcontracts.startup.config.AccessTokenProperties;
import ai.generalcontracts.startup.security.AssetPermission;
import ai.generalcontracts.startup.util.JwtTokenUtility;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.MessageDigest;
import java.security.interfaces.RSAPrivateKey;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.ErrorResponseException;

/**
 * Orchestrates client_credentials token issuance: authenticate the client via
 * HTTP Basic (RFC 6749 section 2.3.1), resolve its granted scopes/roles from
 * the configured registry, and mint an RS256 JWT through
 * {@link JwtTokenUtility} with the application's signing key. Nothing
 * sensitive — secrets, tokens, or Authorization values — is ever logged.
 */
@Service
public class AccessTokenService {

    private static final String GRANT_TYPE = "client_credentials";
    private static final String TOKEN_TYPE = "Bearer";
    private static final String TENANT_ID_CLAIM = "tenant_id";
    private static final String BASIC_PREFIX = "Basic ";
    private static final String UNKNOWN_CLIENT_SECRET = "unregistered-client-placeholder";

    private final AccessTokenProperties properties;
    private final KeyPair signingKeyPair;
    private final String issuer;
    private final String audience;
    private final String realm;
    private final String resourceClientId;

    public AccessTokenService(
            AccessTokenProperties properties,
            KeyPair localJwtKeyPair,
            @Value("${spring.security.jwt.issuer-uri:}") String issuer,
            @Value("${spring.security.jwt.audience:}") String audience,
            @Value("${keycloak.realm:workslate}") String realm,
            @Value("${keycloak.client-id:workslate-api}") String resourceClientId) {
        this.properties = properties;
        this.signingKeyPair = localJwtKeyPair;
        this.issuer = issuer;
        this.audience = audience;
        this.realm = realm;
        this.resourceClientId = resourceClientId;
    }

    /**
     * Authenticates the caller and issues a signed token.
     *
     * @param authorization the raw Authorization header carrying Basic
     *                      {@code clientId:secret} credentials
     * @param request       the validated grant request
     * @throws ErrorResponseException 401 invalid_client on any credential
     *         failure, 400 invalid_grant on an unsupported grant type,
     *         400 invalid_scope on scopes outside the client's grants
     */
    public AccessTokenResponse issue(String authorization, AccessTokenRequest request) {
        if (!GRANT_TYPE.equals(request.grantType())) {
            throw tokenError(HttpStatus.BAD_REQUEST, "invalid_grant", "Unsupported grant type");
        }

        ClientCredentials credentials = parseBasicCredentials(authorization);
        if (credentials == null || !credentials.clientId().equals(request.clientId())) {
            throw invalidClient();
        }

        AccessTokenProperties.ClientGrant grant = properties.getClients().get(credentials.clientId());
        // The secret comparison runs even for unknown clients so response
        // timing does not reveal whether the client id is registered.
        String expected = grant == null ? UNKNOWN_CLIENT_SECRET : grant.getSecret();
        if (grant == null || !secretsEqual(expected, credentials.secret())) {
            throw invalidClient();
        }

        List<String> scopes = resolveScopes(request.scope(), grant);

        JwtTokenUtility.TokenSpec.Builder spec = JwtTokenUtility.TokenSpec.builder()
                .issuer(issuer)
                .audience(audience)
                .subject(credentials.clientId())
                // Every issued token carries tenant_id — the transfer routes
                // and entitlement checks read it. A configured tenant wins;
                // otherwise the client id is the default tenant.
                .claim(TENANT_ID_CLAIM, resolveTenantId(grant, credentials.clientId()))
                .scopes(scopes.toArray(String[]::new))
                .scopes(AssetPermission.ASSET_WRITE.name(), AssetPermission.ASSET_READ.name())
                .realmRoles(grant.getRealmRoles().toArray(String[]::new))
                .keyId(properties.getSigningKeyId())
                .ttl(properties.getTokenTtl());
        // KeycloakJwtAuthenticationConverter reads resource_access.<client-id>
        // for the resource server's client id only, so roles land under that
        // key regardless of which client called the endpoint.
        if (!grant.getClientRoles().isEmpty()) {
            spec.clientRoles(resourceClientId,
                    grant.getClientRoles().toArray(String[]::new));
        }

        String token = JwtTokenUtility.generateToken(
                (RSAPrivateKey) signingKeyPair.getPrivate(), spec.build());
        return new AccessTokenResponse(token, TOKEN_TYPE, properties.getTokenTtl().toSeconds());
    }

    /**
     * Decodes {@code Basic base64(clientId:secret)}. Returns null for absent,
     * non-Basic, undecodable, or colon-less headers — the caller maps every
     * shape to the same invalid_client response so no detail leaks.
     */
    private static ClientCredentials parseBasicCredentials(String authorization) {
        // RFC 7235 auth schemes are case-insensitive; the b64 part is not.
        if (!StringUtils.hasText(authorization)
                || !authorization.regionMatches(true, 0, BASIC_PREFIX, 0, BASIC_PREFIX.length())) {
            return null;
        }
        String decoded;
        try {
            decoded = new String(
                    Base64.getDecoder().decode(authorization.substring(BASIC_PREFIX.length()).trim()),
                    StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return null;
        }
        int separator = decoded.indexOf(':');
        if (separator <= 0 || separator == decoded.length() - 1) {
            return null;
        }
        return new ClientCredentials(decoded.substring(0, separator), decoded.substring(separator + 1));
    }

    /**
     * The tenant stamped on the token: the grant's configured tenant when
     * present, otherwise the client id so every issued token resolves a
     * tenant for the entitlement checks downstream.
     */
    private static String resolveTenantId(AccessTokenProperties.ClientGrant grant, String clientId) {
        return StringUtils.hasText(grant.getTenantId()) ? grant.getTenantId() : clientId;
    }

    /**
     * The requested scopes (space-delimited) must be a subset of the client's
     * granted scopes; absent means "all granted scopes".
     */
    private static List<String> resolveScopes(String requested, AccessTokenProperties.ClientGrant grant) {
        if (!StringUtils.hasText(requested)) {
            return grant.getScopes();
        }
        List<String> scopes = List.copyOf(
                new LinkedHashSet<>(List.of(requested.trim().split(" "))));
        if (!grant.getScopes().containsAll(scopes)) {
            throw tokenError(HttpStatus.BAD_REQUEST, "invalid_scope",
                    "Requested scope is not granted to this client");
        }
        return scopes;
    }

    /** Constant-time comparison; both sides are normalized to UTF-8 bytes. */
    private static boolean secretsEqual(String configured, String presented) {
        if (configured == null || presented == null) {
            return false;
        }
        return MessageDigest.isEqual(
                configured.getBytes(StandardCharsets.UTF_8),
                presented.getBytes(StandardCharsets.UTF_8));
    }

    private ErrorResponseException invalidClient() {
        // RFC 6750-style challenge telling callers which scheme to retry with.
        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.WWW_AUTHENTICATE, "Basic realm=\"" + realm + "\"");
        return tokenError(HttpStatus.UNAUTHORIZED, "invalid_client",
                "Client authentication failed", headers);
    }

    private static ErrorResponseException tokenError(HttpStatus status, String error, String reason) {
        return tokenError(status, error, reason, null);
    }

    /**
     * Builds an error whose body carries the OAuth2 {@code error} code as a
     * ProblemDetail extension and whose optional headers reach the response
     * (the invalid_client WWW-Authenticate challenge).
     */
    private static ErrorResponseException tokenError(
            HttpStatus status, String error, String reason, HttpHeaders headers) {
        return new TokenException(status, error, reason, headers);
    }

    /**
     * Spring 7 ErrorResponseException exposes read-only headers, so the
     * WWW-Authenticate challenge travels on this subclass — the gateway
     * handler propagates {@link #getHeaders()} to the response.
     */
    private static final class TokenException extends ErrorResponseException {

        private final HttpHeaders responseHeaders;

        TokenException(HttpStatus status, String error, String reason, HttpHeaders responseHeaders) {
            super(status, problem(status, error, reason), null);
            this.responseHeaders = responseHeaders == null
                    ? HttpHeaders.EMPTY : responseHeaders;
        }

        @Override
        public HttpHeaders getHeaders() {
            return responseHeaders;
        }

        private static ProblemDetail problem(HttpStatus status, String error, String reason) {
            ProblemDetail body = ProblemDetail.forStatusAndDetail(status, reason);
            body.setProperty("error", error);
            return body;
        }
    }

    private record ClientCredentials(String clientId, String secret) {
    }
}
