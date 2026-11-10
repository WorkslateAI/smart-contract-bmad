package ai.generalcontracts.startup.util;

import ai.generalcontracts.startup.security.KeycloakJwtAuthenticationConverter;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.security.KeyPair;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Covers {@link JwtTokenUtility}: key generation, token minting, JWK export,
 * the local decoder's full validator chain, {@code TokenSpec} builder rules,
 * and the 72-hour all-endpoints preset.
 */
class JwtTokenUtilityTest {
    // Mirrors the local workslate realm fixture: issuer, audience/client id,
    // and a Keycloak-style UUID subject.
    private static final String ISSUER = "http://localhost:7090/realms/workslate";
    private static final String AUDIENCE = "workslate-api";
    private static final String CLIENT_ID = "workslate-api";
    private static final String SUBJECT = "b7d9c2e1-4f3a-4c5b-9d8e-1a2b3c4d5e6f";

    private KeyPair keyPair;
    private RSAPrivateKey privateKey;
    private RSAPublicKey publicKey;
    private JwtDecoder decoder;

    @BeforeEach
    void setUp() {
        keyPair = JwtTokenUtility.generateKeyPair();
        privateKey = (RSAPrivateKey) keyPair.getPrivate();
        publicKey = (RSAPublicKey) keyPair.getPublic();
        decoder = JwtTokenUtility.localJwtDecoder(publicKey, ISSUER, AUDIENCE);
    }

    // ---------------------------------------------------------------
    // generateToken: claims, headers, and validator-chain acceptance
    // ---------------------------------------------------------------

    @Test
    void generatedTokenPassesTheFullValidatorChain() {
        String token = JwtTokenUtility.generateToken(privateKey,
                JwtTokenUtility.TokenSpec.builder()
                        .issuer(ISSUER)
                        .audience(AUDIENCE)
                        .subject(SUBJECT)
                        .scopes("OPS_READ", "ORDER_READ")
                        .keyId("test-key-1")
                        .build());

        assertValidSignature(token);
        Jwt jwt = decoder.decode(token);

        assertThat(jwt.getTokenValue()).isEqualTo(token);
        assertThat(jwt.getIssuer().toString()).isEqualTo(ISSUER);
        assertThat(jwt.getAudience()).containsExactly(AUDIENCE);
        assertThat(jwt.getSubject()).isEqualTo(SUBJECT);
        assertThat(jwt.getId()).isNotBlank();
        assertThat(jwt.getIssuedAt()).isNotNull();
        assertThat(jwt.getNotBefore()).isEqualTo(jwt.getIssuedAt());
        assertThat(jwt.getExpiresAt()).isAfter(jwt.getIssuedAt());
        assertThat(jwt.getHeaders().get("typ")).isEqualTo("at+jwt");
        assertThat(jwt.getHeaders().get("kid")).isEqualTo("test-key-1");
        assertThat(jwt.getHeaders().get("alg")).isEqualTo("RS256");
        assertThat(jwt.getClaimAsString("scope")).isEqualTo("OPS_READ ORDER_READ");
    }

    @Test
    void keyIdHeaderIsOmittedWhenNotConfigured() {
        String token = JwtTokenUtility.generateToken(privateKey, minimalSpec().build());

        assertValidSignature(token);
        Jwt jwt = decoder.decode(token);

        assertThat(jwt.getHeaders()).doesNotContainKey("kid");
    }

    @Test
    void scopeClaimPreservesDeclarationOrder() {
        String token = JwtTokenUtility.generateToken(privateKey,
                minimalSpec().scopes("CHAIN_STATUS_READ", "OPS_READ").build());

        assertValidSignature(token);
        assertThat(decoder.decode(token).getClaimAsString("scope"))
                .isEqualTo("CHAIN_STATUS_READ OPS_READ");
    }

    @Test
    void emptyScopeListProducesAnEmptyScopeClaim() {
        String token = JwtTokenUtility.generateToken(privateKey, minimalSpec().build());

        assertValidSignature(token);
        Jwt jwt = decoder.decode(token);
        AbstractAuthenticationToken authentication =
                new KeycloakJwtAuthenticationConverter(CLIENT_ID).convert(jwt);

        assertThat(jwt.getClaimAsString("scope")).isEmpty();
        assertThat(authentication.getAuthorities())
                .extracting(a -> a.getAuthority())
                .noneMatch(a -> a.startsWith("SCOPE_"));
    }

    @Test
    void tokenExpiresAfterTheConfiguredTtl() {
        Duration ttl = Duration.ofMinutes(2);
        String token = JwtTokenUtility.generateToken(privateKey,
                minimalSpec().ttl(ttl).build());

        assertValidSignature(token);
        Jwt jwt = decoder.decode(token);

        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt()))
                .isEqualTo(ttl);
    }

    @Test
    void generatedTokensAreUniquePerCall() {
        JwtTokenUtility.TokenSpec spec = minimalSpec().build();

        String first = JwtTokenUtility.generateToken(privateKey, spec);
        String second = JwtTokenUtility.generateToken(privateKey, spec);

        assertValidSignature(first);
        assertValidSignature(second);
        assertThat(first).isNotEqualTo(second);
        assertThat(decoder.decode(first).getId())
                .isNotEqualTo(decoder.decode(second).getId());
    }

    @Test
    void jwtTokenTypeHeaderIsAccepted() {
        String token = JwtTokenUtility.generateToken(privateKey,
                minimalSpec().tokenType("JWT").build());

        assertValidSignature(token);
        Jwt jwt = decoder.decode(token);

        assertThat(jwt.getHeaders().get("typ")).isEqualTo("JWT");
    }

    // ---------------------------------------------------------------
    // Authentication conversion: scopes, realm roles, client roles
    // ---------------------------------------------------------------

    @Test
    void generatedTokenConvertsToAnAuthenticatedJwtAuthenticationToken() {
        String token = JwtTokenUtility.generateToken(privateKey,
                minimalSpec().scopes("OPS_READ", "ORDER_WRITE").build());
        assertValidSignature(token);
        Jwt jwt = decoder.decode(token);

        AbstractAuthenticationToken authentication =
                new KeycloakJwtAuthenticationConverter(CLIENT_ID).convert(jwt);

        assertThat(authentication).isInstanceOf(JwtAuthenticationToken.class);
        assertThat(authentication.isAuthenticated()).isTrue();
        assertThat(authentication.getName()).isEqualTo(SUBJECT);
        assertThat(authentication.getAuthorities())
                .contains(new SimpleGrantedAuthority("SCOPE_OPS_READ"),
                        new SimpleGrantedAuthority("SCOPE_ORDER_WRITE"));
    }

    @Test
    void realmRolesBecomeRoleAuthoritiesThroughTheKeycloakClaims() {
        String token = JwtTokenUtility.generateToken(privateKey,
                minimalSpec().realmRoles("user", "offline_access").build());
        assertValidSignature(token);
        Jwt jwt = decoder.decode(token);

        @SuppressWarnings("unchecked")
        Map<String, Object> realmAccess = jwt.getClaim("realm_access");
        assertThat(realmAccess)
                .isEqualTo(Map.of("roles", List.of("user", "offline_access")));

        AbstractAuthenticationToken authentication =
                new KeycloakJwtAuthenticationConverter(CLIENT_ID).convert(jwt);

        assertThat(authentication.getAuthorities())
                .contains(new SimpleGrantedAuthority("ROLE_USER"),
                        new SimpleGrantedAuthority("ROLE_OFFLINE_ACCESS"));
    }

    @Test
    void clientRolesBecomeRoleAuthoritiesThroughTheKeycloakClaims() {
        String token = JwtTokenUtility.generateToken(privateKey,
                minimalSpec()
                        .clientRoles(CLIENT_ID, "admin")
                        .clientRoles("other-client", "viewer")
                        .build());
        assertValidSignature(token);
        Jwt jwt = decoder.decode(token);

        @SuppressWarnings("unchecked")
        Map<String, Object> resourceAccess = jwt.getClaim("resource_access");
        assertThat(resourceAccess)
                .isEqualTo(Map.of(
                        CLIENT_ID, Map.of("roles", List.of("admin")),
                        "other-client", Map.of("roles", List.of("viewer"))));

        // The converter only reads roles for its configured client id.
        AbstractAuthenticationToken authentication =
                new KeycloakJwtAuthenticationConverter(CLIENT_ID).convert(jwt);

        assertThat(authentication.getAuthorities())
                .contains(new SimpleGrantedAuthority("ROLE_ADMIN"))
                .doesNotContain(new SimpleGrantedAuthority("ROLE_VIEWER"));
    }

    @Test
    void tokensWithoutRoleGrantsOmitKeycloakRoleClaims() {
        String token = JwtTokenUtility.generateToken(privateKey, minimalSpec().build());
        assertValidSignature(token);
        Jwt jwt = decoder.decode(token);

        assertThat(jwt.hasClaim("realm_access")).isFalse();
        assertThat(jwt.hasClaim("resource_access")).isFalse();

        AbstractAuthenticationToken authentication =
                new KeycloakJwtAuthenticationConverter(CLIENT_ID).convert(jwt);
        assertThat(authentication.getAuthorities())
                .extracting(a -> a.getAuthority())
                .noneMatch(a -> a.startsWith("ROLE_"));
    }

    // ---------------------------------------------------------------
    // localJwtDecoder: every validator rejection path
    // ---------------------------------------------------------------

    @Test
    void wrongIssuerIsRejected() {
        String token = JwtTokenUtility.generateToken(privateKey,
                JwtTokenUtility.TokenSpec.builder()
                        .issuer("https://attacker.example.invalid/")
                        .audience(AUDIENCE)
                        .subject(SUBJECT)
                        .build());

        assertThatThrownBy(() -> decoder.decode(token))
                .isInstanceOf(BadJwtException.class);
    }

    @Test
    void wrongAudienceIsRejected() {
        String token = JwtTokenUtility.generateToken(privateKey,
                JwtTokenUtility.TokenSpec.builder()
                        .issuer(ISSUER)
                        .audience("other-api")
                        .subject(SUBJECT)
                        .build());

        assertThatThrownBy(() -> decoder.decode(token))
                .isInstanceOf(BadJwtException.class);
    }

    @Test
    void missingAudienceIsRejected() {
        String token = sign(new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .subject(SUBJECT)
                .expirationTime(Date.from(Instant.now().plusSeconds(300)))
                .build(), "at+jwt");

        assertThatThrownBy(() -> decoder.decode(token))
                .isInstanceOf(BadJwtException.class);
    }

    @Test
    void missingSubjectIsRejected() {
        String token = sign(new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .expirationTime(Date.from(Instant.now().plusSeconds(300)))
                .build(), "at+jwt");

        assertThatThrownBy(() -> decoder.decode(token))
                .isInstanceOf(BadJwtException.class);
    }

    @Test
    void missingExpirationIsRejected() {
        String token = sign(new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .subject(SUBJECT)
                .build(), "at+jwt");

        assertThatThrownBy(() -> decoder.decode(token))
                .isInstanceOf(BadJwtException.class);
    }

    @Test
    void unsupportedTokenTypeHeaderIsRejected() {
        String token = sign(new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .subject(SUBJECT)
                .expirationTime(Date.from(Instant.now().plusSeconds(300)))
                .build(), "id+jwt");

        assertThatThrownBy(() -> decoder.decode(token))
                .isInstanceOf(BadJwtException.class);
    }

    @Test
    void expiredTokenIsRejected() {
        // The timestamp validator allows 60s of clock skew; a token that
        // expired five minutes ago is well outside it.
        String token = JwtTokenUtility.generateToken(privateKey,
                minimalSpec().ttl(Duration.ofMinutes(-5)).build());

        assertThatThrownBy(() -> decoder.decode(token))
                .isInstanceOf(BadJwtException.class);
    }

    @Test
    void tokenWithFutureNotBeforeIsRejected() {
        String token = sign(new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .subject(SUBJECT)
                .notBeforeTime(Date.from(Instant.now().plus(Duration.ofHours(1))))
                .expirationTime(Date.from(Instant.now().plus(Duration.ofHours(2))))
                .build(), "at+jwt");

        assertThatThrownBy(() -> decoder.decode(token))
                .isInstanceOf(BadJwtException.class);
    }

    @Test
    void tokenSignedWithADifferentKeyIsRejected() {
        KeyPair otherKeyPair = JwtTokenUtility.generateKeyPair();
        String token = JwtTokenUtility.generateToken(
                (RSAPrivateKey) otherKeyPair.getPrivate(), minimalSpec().build());

        assertThatThrownBy(() -> decoder.decode(token))
                .isInstanceOf(BadJwtException.class);
    }

    @Test
    void tamperedTokenIsRejected() {
        String token = JwtTokenUtility.generateToken(privateKey, minimalSpec().build());
        String[] parts = token.split("\\.");
        String tampered = parts[0] + "." + parts[1] + ".AAAA";

        assertThatThrownBy(() -> decoder.decode(tampered))
                .isInstanceOf(BadJwtException.class);
    }

    @Test
    void malformedCompactStringIsRejected() {
        assertThatThrownBy(() -> decoder.decode("not-a-jwt"))
                .isInstanceOf(BadJwtException.class);
    }

    // ---------------------------------------------------------------
    // generateKeyPair / toPublicJwk
    // ---------------------------------------------------------------

    @Test
    void generatedKeyPairIsRsa2048() {
        KeyPair pair = JwtTokenUtility.generateKeyPair();

        assertThat(pair.getPrivate()).isInstanceOf(RSAPrivateKey.class);
        assertThat(pair.getPublic().getAlgorithm()).isEqualTo("RSA");
        assertThat(((RSAPublicKey) pair.getPublic()).getModulus().bitLength())
                .isGreaterThanOrEqualTo(2048);
    }

    @Test
    void successiveKeyPairsAreDistinct() {
        RSAPublicKey other =
                (RSAPublicKey) JwtTokenUtility.generateKeyPair().getPublic();

        assertThat(other.getModulus()).isNotEqualTo(publicKey.getModulus());
    }

    @Test
    void publicJwkContainsOnlyPublicMaterial() throws Exception {
        RSAKey jwk = JwtTokenUtility.toPublicJwk(publicKey, "kid-1");

        assertThat(jwk.getKeyID()).isEqualTo("kid-1");
        assertThat(jwk.isPrivate()).isFalse();
        assertThat(jwk.toRSAPublicKey().getModulus())
                .isEqualTo(publicKey.getModulus());
    }

    @Test
    void publicJwkRoundTripsIntoAWorkingDecoder() throws Exception {
        RSAKey jwk = JwtTokenUtility.toPublicJwk(publicKey, "kid-2");
        JwtDecoder jwkDecoder = JwtTokenUtility.localJwtDecoder(
                jwk.toRSAPublicKey(), ISSUER, AUDIENCE);

        String token = JwtTokenUtility.generateToken(privateKey, minimalSpec().build());

        assertValidSignature(token);
        assertThat(jwkDecoder.decode(token).getSubject()).isEqualTo(SUBJECT);
    }

    // ---------------------------------------------------------------
    // TokenSpec builder rules
    // ---------------------------------------------------------------

    @Test
    void tokenSpecRejectsMissingRequiredClaims() {
        assertThatThrownBy(() -> JwtTokenUtility.TokenSpec.builder()
                .audience(AUDIENCE).subject(SUBJECT).build())
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("issuer");
        assertThatThrownBy(() -> JwtTokenUtility.TokenSpec.builder()
                .issuer(ISSUER).subject(SUBJECT).build())
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("audience");
        assertThatThrownBy(() -> JwtTokenUtility.TokenSpec.builder()
                .issuer(ISSUER).audience(AUDIENCE).build())
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("subject");
    }

    @Test
    void tokenSpecRejectsUnsupportedTokenType() {
        assertThatThrownBy(() -> minimalSpec().tokenType("id+jwt").build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("tokenType");
    }

    @Test
    void tokenSpecRejectsNullTokenTypeAndTtl() {
        assertThatThrownBy(() -> minimalSpec().tokenType(null).build())
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("tokenType");
        assertThatThrownBy(() -> minimalSpec().ttl(null).build())
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("ttl");
    }

    @Test
    void tokenSpecDefaultsToFiveHourTtlAndAtJwtType() {
        JwtTokenUtility.TokenSpec spec = minimalSpec().build();

        assertThat(spec.ttl()).isEqualTo(Duration.ofHours(5));
        assertThat(spec.tokenType()).isEqualTo("at+jwt");
        assertThat(spec.scopes()).isEmpty();
        assertThat(spec.realmRoles()).isEmpty();
        assertThat(spec.clientRoles()).isEmpty();
        assertThat(spec.keyId()).isNull();
    }

    @Test
    void scopesAndRolesAccumulateAcrossBuilderCalls() {
        JwtTokenUtility.TokenSpec spec = minimalSpec()
                .scopes("OPS_READ")
                .scopes("ORDER_READ", "ORDER_WRITE")
                .realmRoles("user")
                .realmRoles("admin")
                .clientRoles(CLIENT_ID, "admin")
                .clientRoles(CLIENT_ID, "viewer")
                .build();

        assertThat(spec.scopes())
                .containsExactly("OPS_READ", "ORDER_READ", "ORDER_WRITE");
        assertThat(spec.realmRoles()).containsExactly("user", "admin");
        assertThat(spec.clientRoles().get(CLIENT_ID))
                .containsExactly("admin", "viewer");
    }

    @Test
    void builtSpecIsIsolatedFromLaterBuilderMutation() {
        JwtTokenUtility.TokenSpec.Builder builder =
                minimalSpec().scopes("OPS_READ");
        JwtTokenUtility.TokenSpec first = builder.build();
        JwtTokenUtility.TokenSpec second = builder.scopes("ORDER_READ").build();

        assertThat(first.scopes()).containsExactly("OPS_READ");
        assertThat(second.scopes()).containsExactly("OPS_READ", "ORDER_READ");
    }

    @Test
    void specCollectionsAreImmutable() {
        JwtTokenUtility.TokenSpec spec = minimalSpec()
                .scopes("OPS_READ")
                .clientRoles(CLIENT_ID, "admin")
                .build();

        assertThatThrownBy(() -> spec.scopes().add("X"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> spec.clientRoles().put("other", List.of()))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    // ---------------------------------------------------------------
    // allEndpointsSpec: the 72-hour, every-route preset
    // ---------------------------------------------------------------

    @Test
    void allEndpointsSpecCarriesEveryRouteGrantAndSeventyTwoHourTtl() {
        JwtTokenUtility.TokenSpec spec =
                JwtTokenUtility.allEndpointsSpec(ISSUER, AUDIENCE, SUBJECT);

        assertThat(spec.ttl()).isEqualTo(Duration.ofHours(72));
        assertThat(spec.scopes()).containsExactly(
                "OPS_READ", "ORDER_READ", "ORDER_WRITE", "CHAIN_STATUS_READ");
        assertThat(spec.realmRoles()).containsExactly("user", "admin");
        assertThat(spec.issuer()).isEqualTo(ISSUER);
        assertThat(spec.audience()).isEqualTo(AUDIENCE);
        assertThat(spec.subject()).isEqualTo(SUBJECT);
    }

    @Test
    void allEndpointsTokenPassesValidationAndGrantsEveryAuthority() {
        String token = JwtTokenUtility.generateToken(privateKey,
                JwtTokenUtility.allEndpointsSpec(ISSUER, AUDIENCE, SUBJECT));

        assertValidSignature(token);
        Jwt jwt = decoder.decode(token);
        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt()))
                .isEqualTo(Duration.ofHours(72));

        AbstractAuthenticationToken authentication =
                new KeycloakJwtAuthenticationConverter(CLIENT_ID).convert(jwt);

        // Every authority checked by SecurityConfiguration's audited()
        // matchers plus the role-gated route families.
        assertThat(authentication.getAuthorities())
                .contains(
                        new SimpleGrantedAuthority("SCOPE_OPS_READ"),
                        new SimpleGrantedAuthority("SCOPE_ORDER_READ"),
                        new SimpleGrantedAuthority("SCOPE_ORDER_WRITE"),
                        new SimpleGrantedAuthority("SCOPE_CHAIN_STATUS_READ"),
                        new SimpleGrantedAuthority("ROLE_USER"),
                        new SimpleGrantedAuthority("ROLE_ADMIN"));
    }

    @Test
    void allEndpointsSpecWithKeyIdStampsTheKidHeader() {
        String token = JwtTokenUtility.generateToken(privateKey,
                JwtTokenUtility.allEndpointsSpec(ISSUER, AUDIENCE, SUBJECT, "dev-key-1"));

        assertValidSignature(token);
        assertThat(decoder.decode(token).getHeaders().get("kid"))
                .isEqualTo("dev-key-1");
    }

    @Test
    void allEndpointsSpecRejectsMissingArguments() {
        assertThatThrownBy(() ->
                JwtTokenUtility.allEndpointsSpec(null, AUDIENCE, SUBJECT))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("issuer");
        assertThatThrownBy(() ->
                JwtTokenUtility.allEndpointsSpec(ISSUER, null, SUBJECT))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("audience");
        assertThatThrownBy(() ->
                JwtTokenUtility.allEndpointsSpec(ISSUER, AUDIENCE, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("subject");
    }

    // ---------------------------------------------------------------
    // Per-endpoint tokens: a valid signed JWT for every protected route
    // ---------------------------------------------------------------

    /**
     * Every protected route family declared by SecurityConfiguration's
     * authorizeHttpRequests matchers, the TokenSpec that satisfies it, and
     * the authority its audited() matcher requires. The /api/transfers
     * matchers only require an authenticated JWT principal, so their
     * required authority is null.
     */
    static Stream<Arguments> protectedEndpoints() {
        return Stream.of(
                Arguments.of("GET /actuator/**",
                        minimalSpec().scopes("OPS_READ").build(), "SCOPE_OPS_READ"),
                Arguments.of("GET /api/orders",
                        minimalSpec().scopes("ORDER_READ").build(), "SCOPE_ORDER_READ"),
                Arguments.of("POST /api/orders",
                        minimalSpec().scopes("ORDER_WRITE").build(), "SCOPE_ORDER_WRITE"),
                Arguments.of("GET /api/chain/status",
                        minimalSpec().scopes("CHAIN_STATUS_READ").build(), "SCOPE_CHAIN_STATUS_READ"),
                Arguments.of("POST /api/transfers",
                        minimalSpec().build(), null),
                Arguments.of("GET /api/transfers/{id}",
                        minimalSpec().build(), null),
                Arguments.of("GET /api/user/**",
                        minimalSpec().realmRoles("user").build(), "ROLE_USER"),
                Arguments.of("GET /api/admin/**",
                        minimalSpec().realmRoles("admin").build(), "ROLE_ADMIN"));
    }

    @ParameterizedTest(name = "valid signed JWT for {0}")
    @MethodSource("protectedEndpoints")
    void endpointTokenIsSignedValidAndGrantsItsRequiredAuthority(
            String endpoint, JwtTokenUtility.TokenSpec spec, String requiredAuthority) {
        String token = JwtTokenUtility.generateToken(privateKey, spec);

        assertValidSignature(token);
        Jwt jwt = decoder.decode(token);

        AbstractAuthenticationToken authentication =
                new KeycloakJwtAuthenticationConverter(CLIENT_ID).convert(jwt);

        assertThat(authentication).isInstanceOf(JwtAuthenticationToken.class);
        assertThat(authentication.isAuthenticated()).isTrue();
        if (requiredAuthority != null) {
            assertThat(authentication.getAuthorities())
                    .as("token for %s must grant %s", endpoint, requiredAuthority)
                    .contains(new SimpleGrantedAuthority(requiredAuthority));
        }
    }

    @ParameterizedTest(name = "all-endpoints token grants {0}")
    @MethodSource("protectedEndpoints")
    void allEndpointsTokenSatisfiesEveryProtectedRoute(
            String endpoint, JwtTokenUtility.TokenSpec ignored, String requiredAuthority) {
        String token = JwtTokenUtility.generateToken(privateKey,
                JwtTokenUtility.allEndpointsSpec(ISSUER, AUDIENCE, SUBJECT));

        assertValidSignature(token);
        AbstractAuthenticationToken authentication =
                new KeycloakJwtAuthenticationConverter(CLIENT_ID).convert(decoder.decode(token));

        assertThat(authentication).isInstanceOf(JwtAuthenticationToken.class);
        assertThat(authentication.isAuthenticated()).isTrue();
        if (requiredAuthority != null) {
            assertThat(authentication.getAuthorities())
                    .as("all-endpoints token must grant %s for %s",
                            requiredAuthority, endpoint)
                    .contains(new SimpleGrantedAuthority(requiredAuthority));
        }
    }

    // ---------------------------------------------------------------
    // helpers
    // ---------------------------------------------------------------

    private static JwtTokenUtility.TokenSpec.Builder minimalSpec() {
        return JwtTokenUtility.TokenSpec.builder()
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .subject(SUBJECT);
    }

    /**
     * Asserts the compact token carries a valid RS256 signature from this
     * test's key pair, so every happy-path decode is proven to run against a
     * genuinely signed token.
     */
    private void assertValidSignature(String token) {
        try {
            assertThat(SignedJWT.parse(token).verify(new RSASSAVerifier(publicKey)))
                    .as("token must carry a valid RS256 signature")
                    .isTrue();
        } catch (java.text.ParseException | JOSEException e) {
            throw new AssertionError("Failed to verify test token signature", e);
        }
    }

    /**
     * Signs claims directly so the tests can mint tokens the builder would
     * refuse to describe (missing sub/exp/aud, unsupported typ).
     */
    private String sign(JWTClaimsSet claims, String tokenType) {
        try {
            SignedJWT jwt = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.RS256)
                            .type(new JOSEObjectType(tokenType))
                            .build(),
                    claims);
            jwt.sign(new RSASSASigner(privateKey));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new AssertionError("Failed to sign test token", e);
        }
    }
}
