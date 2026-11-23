package ai.generalcontracts.startup.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ai.generalcontracts.contracts.dto.AccessTokenRequest;
import ai.generalcontracts.contracts.dto.AccessTokenResponse;
import ai.generalcontracts.startup.config.AccessTokenProperties;
import ai.generalcontracts.startup.util.JwtTokenUtility;
import com.nimbusds.jose.jwk.JWKSet;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.web.ErrorResponseException;

import static ai.generalcontracts.startup.util.JWTDecode.jwtValidators;

/**
 * Covers {@link AccessTokenService}: Basic client authentication, scope
 * resolution, claim construction, kid stamping, expiry enforcement, and JWK
 * resolution of minted tokens through an in-process JWKS endpoint — the same
 * validation path the resource server uses against jwk-set-uri.
 */
class AccessTokenServiceTest {

    private static final String ISSUER = "https://keycloak.test.invalid/realms/workslate";
    private static final String AUDIENCE = "workslate-api";
    private static final String REALM = "workslate";
    private static final String KEY_ID = "workslate-local-dev";
    private static final String CLIENT_ID = "application-client";
    private static final String CLIENT_SECRET = "access-token-test-secret";

    private KeyPair keyPair;
    private JwtDecoder decoder;
    private AccessTokenService service;
    private HttpServer jwksServer;

    @BeforeEach
    void setUp() {
        keyPair = JwtTokenUtility.generateKeyPair();
        decoder = JwtTokenUtility.localJwtDecoder(
                (RSAPublicKey) keyPair.getPublic(), ISSUER, AUDIENCE);
        service = new AccessTokenService(
                properties(testClient()), keyPair, ISSUER, AUDIENCE, REALM, AUDIENCE);
    }

    @AfterEach
    void tearDown() {
        if (jwksServer != null) {
            jwksServer.stop(0);
        }
    }

    // ---------------------------------------------------------------
    // Happy path: claims, kid, expires_in, scope subset
    // ---------------------------------------------------------------

    @Test
    void validClientGetsSignedTokenWithRequiredClaims() {
        AccessTokenResponse response = service.issue(
                basic(CLIENT_ID, CLIENT_SECRET), request(CLIENT_ID, "client_credentials", null));

        assertThat(response.tokenType()).isEqualTo("Bearer");
        assertThat(response.expiresIn()).isEqualTo(Duration.ofHours(72).toSeconds());

        Jwt jwt = decoder.decode(response.accessToken());
        assertThat(jwt.getIssuer().toString()).isEqualTo(ISSUER);
        assertThat(jwt.getAudience()).containsExactly(AUDIENCE);
        assertThat(jwt.getSubject()).isEqualTo(CLIENT_ID);
        assertThat(jwt.getIssuedAt()).isNotNull();
        assertThat(jwt.getExpiresAt()).isEqualTo(jwt.getIssuedAt().plus(Duration.ofHours(72)));
        assertThat(jwt.getId()).isNotBlank();
        assertThat(jwt.getHeaders().get("alg")).isEqualTo("RS256");
        assertThat(jwt.getHeaders().get("kid")).isEqualTo(KEY_ID);
        assertThat(jwt.getHeaders().get("typ")).isEqualTo("at+jwt");
        assertThat(jwt.getClaimAsString("scope"))
                .isEqualTo("ORDER_READ ORDER_WRITE CHAIN_STATUS_READ ASSET_WRITE ASSET_READ");
        // No tenant configured on the grant: the client id is the default tenant.
        assertThat(jwt.getClaimAsString("tenant_id")).isEqualTo(CLIENT_ID);
    }

    @Test
    void configuredTenantIdOverridesClientIdDefault() {
        AccessTokenProperties.ClientGrant tenantBound = testClient();
        tenantBound.setTenantId("tenant-1");
        AccessTokenService tenantAware = new AccessTokenService(
                properties(tenantBound), keyPair, ISSUER, AUDIENCE, REALM, AUDIENCE);

        AccessTokenResponse response = tenantAware.issue(
                basic(CLIENT_ID, CLIENT_SECRET), request(CLIENT_ID, "client_credentials", null));

        Jwt jwt = decoder.decode(response.accessToken());
        assertThat(jwt.getClaimAsString("tenant_id")).isEqualTo("tenant-1");
    }

    @Test
    void grantedRolesFlowIntoKeycloakClaims() {
        AccessTokenResponse response = service.issue(
                basic(CLIENT_ID, CLIENT_SECRET), request(CLIENT_ID, "client_credentials", null));

        Jwt jwt = decoder.decode(response.accessToken());
        @SuppressWarnings("unchecked")
        Map<String, Object> realmAccess = jwt.getClaim("realm_access");
        @SuppressWarnings("unchecked")
        Map<String, Object> resourceAccess = jwt.getClaim("resource_access");
        assertThat(realmAccess).isEqualTo(Map.of("roles", List.of("user")));
        assertThat(resourceAccess)
                .isEqualTo(Map.of(AUDIENCE, Map.of("roles", List.of("admin"))));
    }

    @Test
    void requestedScopeSubsetIsHonoured() {
        AccessTokenResponse response = service.issue(basic(CLIENT_ID, CLIENT_SECRET),
                request(CLIENT_ID, "client_credentials", "ORDER_READ CHAIN_STATUS_READ"));

        Jwt jwt = decoder.decode(response.accessToken());
        assertThat(jwt.getClaimAsString("scope"))
                .isEqualTo("ORDER_READ CHAIN_STATUS_READ ASSET_WRITE ASSET_READ");
    }

    @Test
    void clientWithoutRolesOmitsRoleClaims() {
        AccessTokenProperties.ClientGrant minimal = new AccessTokenProperties.ClientGrant();
        minimal.setSecret(CLIENT_SECRET);
        minimal.setScopes(List.of("ORDER_READ"));
        AccessTokenService roleless = new AccessTokenService(
                properties(minimal), keyPair, ISSUER, AUDIENCE, REALM, AUDIENCE);

        AccessTokenResponse response = roleless.issue(
                basic(CLIENT_ID, CLIENT_SECRET), request(CLIENT_ID, "client_credentials", null));

        Jwt jwt = decoder.decode(response.accessToken());
        assertThat(jwt.getClaimAsString("scope")).isEqualTo("ORDER_READ ASSET_WRITE ASSET_READ");
        assertThat(jwt.getClaims())
                .doesNotContainKeys("realm_access", "resource_access");
    }

    @Test
    void duplicateRequestedScopesAreCollapsed() {
        AccessTokenResponse response = service.issue(basic(CLIENT_ID, CLIENT_SECRET),
                request(CLIENT_ID, "client_credentials", "ORDER_READ ORDER_READ"));

        Jwt jwt = decoder.decode(response.accessToken());
        assertThat(jwt.getClaimAsString("scope")).isEqualTo("ORDER_READ ASSET_WRITE ASSET_READ");
    }

    @Test
    void lowercaseBasicSchemeIsAccepted() {
        AccessTokenResponse response = service.issue(
                "basic " + basic(CLIENT_ID, CLIENT_SECRET).substring(BASIC.length()),
                request(CLIENT_ID, "client_credentials", null));

        assertThat(response.tokenType()).isEqualTo("Bearer");
    }

    @Test
    void customTtlIsHonoured() {
        AccessTokenProperties properties = properties(testClient());
        properties.setTokenTtl(Duration.ofMinutes(30));
        AccessTokenService shortLived = new AccessTokenService(
                properties, keyPair, ISSUER, AUDIENCE, REALM, AUDIENCE);

        AccessTokenResponse response = shortLived.issue(
                basic(CLIENT_ID, CLIENT_SECRET), request(CLIENT_ID, "client_credentials", null));

        assertThat(response.expiresIn()).isEqualTo(1800);
        Jwt jwt = decoder.decode(response.accessToken());
        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt()))
                .isEqualTo(Duration.ofMinutes(30));
    }

    // ---------------------------------------------------------------
    // Client authentication failures -> 401 invalid_client
    // ---------------------------------------------------------------

    @Test
    void missingAuthorizationHeaderIsRejected() {
        assertThatThrownBy(() -> service.issue(null, request(CLIENT_ID, "client_credentials", null)))
                .isInstanceOfSatisfying(ErrorResponseException.class, e -> {
                    assertThat(e.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
                    assertThat(e.getBody().getProperties()).containsEntry("error", "invalid_client");
                    assertThat(e.getHeaders().getFirst("WWW-Authenticate"))
                            .isEqualTo("Basic realm=\"" + REALM + "\"");
                });
    }

    @Test
    void nonBasicSchemeIsRejected() {
        assertThatThrownBy(() -> service.issue(
                        "Bearer abc.def.ghi", request(CLIENT_ID, "client_credentials", null)))
                .isInstanceOfSatisfying(ErrorResponseException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    @Test
    void undecodableBasicHeaderIsRejected() {
        assertThatThrownBy(() -> service.issue(
                        "Basic !!!not-base64!!!", request(CLIENT_ID, "client_credentials", null)))
                .isInstanceOfSatisfying(ErrorResponseException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    @Test
    void wrongSecretIsRejected() {
        assertThatThrownBy(() -> service.issue(
                        basic(CLIENT_ID, "wrong-secret"), request(CLIENT_ID, "client_credentials", null)))
                .isInstanceOfSatisfying(ErrorResponseException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    @Test
    void unknownClientIsRejected() {
        assertThatThrownBy(() -> service.issue(
                        basic("ghost-client", CLIENT_SECRET), request("ghost-client", "client_credentials", null)))
                .isInstanceOfSatisfying(ErrorResponseException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    @Test
    void bodyClientIdMustMatchBasicClientId() {
        assertThatThrownBy(() -> service.issue(
                        basic(CLIENT_ID, CLIENT_SECRET), request("other-client", "client_credentials", null)))
                .isInstanceOfSatisfying(ErrorResponseException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    @Test
    void emptyClientRegistryFailsClosed() {
        AccessTokenService noClients = new AccessTokenService(
                new AccessTokenProperties(), keyPair, ISSUER, AUDIENCE, REALM, AUDIENCE);

        assertThatThrownBy(() -> noClients.issue(
                        basic(CLIENT_ID, CLIENT_SECRET), request(CLIENT_ID, "client_credentials", null)))
                .isInstanceOfSatisfying(ErrorResponseException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    // ---------------------------------------------------------------
    // Grant and scope validation -> 400
    // ---------------------------------------------------------------

    @Test
    void unsupportedGrantTypeIsRejected() {
        assertThatThrownBy(() -> service.issue(
                        basic(CLIENT_ID, CLIENT_SECRET), request(CLIENT_ID, "password", null)))
                .isInstanceOfSatisfying(ErrorResponseException.class, e -> {
                    assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(e.getBody().getProperties()).containsEntry("error", "invalid_grant");
                });
    }

    @Test
    void ungrantedScopeIsRejected() {
        assertThatThrownBy(() -> service.issue(basic(CLIENT_ID, CLIENT_SECRET),
                        request(CLIENT_ID, "client_credentials", "ORDER_READ OPS_READ")))
                .isInstanceOfSatisfying(ErrorResponseException.class, e -> {
                    assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(e.getBody().getProperties()).containsEntry("error", "invalid_scope");
                });
    }

    // ---------------------------------------------------------------
    // JWK validation and expiry
    // ---------------------------------------------------------------

    @Test
    void mintedTokenValidatesAgainstJwkSetUri() throws IOException {
        // Publish the signing key's public half the way a deployment would.
        JWKSet jwkSet = new JWKSet(List.of(
                JwtTokenUtility.toPublicJwk((RSAPublicKey) keyPair.getPublic(), KEY_ID)));
        JwtDecoder jwksDecoder = jwksDecoder(jwkSet);

        AccessTokenResponse response = service.issue(
                basic(CLIENT_ID, CLIENT_SECRET), request(CLIENT_ID, "client_credentials", null));

        Jwt jwt = jwksDecoder.decode(response.accessToken());
        assertThat(jwt.getSubject()).isEqualTo(CLIENT_ID);
        assertThat(jwt.getHeaders().get("kid")).isEqualTo(KEY_ID);
    }

    @Test
    void tokenWithUnpublishedKidIsRejectedByJwkSet() throws IOException {
        // JWKS publishes the same key under a different kid: kid resolution fails.
        JWKSet jwkSet = new JWKSet(List.of(
                JwtTokenUtility.toPublicJwk((RSAPublicKey) keyPair.getPublic(), "other-kid")));
        JwtDecoder jwksDecoder = jwksDecoder(jwkSet);

        AccessTokenResponse response = service.issue(
                basic(CLIENT_ID, CLIENT_SECRET), request(CLIENT_ID, "client_credentials", null));

        assertThatThrownBy(() -> jwksDecoder.decode(response.accessToken()))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void expiredMintedTokenIsRejected() {
        AccessTokenProperties properties = properties(testClient());
        // TTL far enough in the past to exceed the decoder's 60s clock skew.
        properties.setTokenTtl(Duration.ofMinutes(-5));
        AccessTokenService expiredIssuer = new AccessTokenService(
                properties, keyPair, ISSUER, AUDIENCE, REALM, AUDIENCE);

        AccessTokenResponse response = expiredIssuer.issue(
                basic(CLIENT_ID, CLIENT_SECRET), request(CLIENT_ID, "client_credentials", null));

        assertThatThrownBy(() -> decoder.decode(response.accessToken()))
                .isInstanceOf(BadJwtException.class);
    }

    // ---------------------------------------------------------------
    // helpers
    // ---------------------------------------------------------------

    private static AccessTokenProperties properties(AccessTokenProperties.ClientGrant client) {
        AccessTokenProperties properties = new AccessTokenProperties();
        properties.getClients().put(CLIENT_ID, client);
        return properties;
    }

    private static AccessTokenProperties.ClientGrant testClient() {
        AccessTokenProperties.ClientGrant grant = new AccessTokenProperties.ClientGrant();
        grant.setSecret(CLIENT_SECRET);
        grant.setScopes(List.of("ORDER_READ", "ORDER_WRITE", "CHAIN_STATUS_READ"));
        grant.setRealmRoles(List.of("user"));
        grant.setClientRoles(List.of("admin"));
        return grant;
    }

    private static AccessTokenRequest request(String clientId, String grantType, String scope) {
        return new AccessTokenRequest(clientId, grantType, scope);
    }

    private static final String BASIC = "Basic ";

    private static String basic(String clientId, String secret) {
        return BASIC + Base64.getEncoder()
                .encodeToString((clientId + ':' + secret).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Serves {@code jwkSet} on an in-process JWKS endpoint and builds the
     * decoder exactly as {@code SecurityConfiguration.buildNimbusDecoder}
     * (package-private) does — jwk-set-uri plus the shared jwtValidators
     * chain of issuer/audience/subject/expiry/token-type checks.
     */
    private JwtDecoder jwksDecoder(JWKSet jwkSet) throws IOException {
        jwksServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        jwksServer.createContext("/jwks", exchange -> {
            byte[] body = jwkSet.toString(false).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });
        jwksServer.start();
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(
                "http://127.0.0.1:" + jwksServer.getAddress().getPort() + "/jwks")
                .build();
        decoder.setJwtValidator(jwtValidators(ISSUER, AUDIENCE));
        return decoder;
    }
}
