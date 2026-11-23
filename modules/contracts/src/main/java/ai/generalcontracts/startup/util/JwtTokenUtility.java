package ai.generalcontracts.startup.util;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static ai.generalcontracts.startup.util.JWTDecode.jwtValidators;

/**
 * Signs Keycloak-shaped access tokens for local development and tests so a
 * caller can exercise every protected route without a live realm. The decoder
 * produced here runs the same validator chain as
 * {@link SecurityConfiguration}'s Nimbus decoder, so generated tokens pass (or
 * fail) exactly like realm-issued ones.
 */
public final class JwtTokenUtility {

    private static final int RSA_KEY_SIZE = 2048;
    private static final Duration DEFAULT_TTL = Duration.ofMinutes(5*60); // 5 hours
    private static final String DEFAULT_TOKEN_TYPE = "at+jwt";
    private static final List<String> SUPPORTED_TOKEN_TYPES = List.of("at+jwt", "JWT");

    /**
     * Lifetime of the all-endpoints development token.
     */
    public static final Duration ALL_ENDPOINTS_TTL = Duration.ofHours(72);

    // Every authority checked by SecurityConfiguration's audited() matchers.
    private static final List<String> ALL_ENDPOINT_SCOPES =
            List.of("OPS_READ", "ORDER_READ", "ORDER_WRITE", "CHAIN_STATUS_READ");
    private static final List<String> ALL_ENDPOINT_REALM_ROLES =
            List.of("user", "admin");

    private JwtTokenUtility() {
    }

    /**
     * Token specification granting access to every protected route: all
     * scope-gated matchers plus the {@code ROLE_USER}/{@code ROLE_ADMIN}
     * routes, valid for {@link #ALL_ENDPOINTS_TTL} (72 hours).
     */
    public static TokenSpec allEndpointsSpec(String issuer, String audience, String subject) {
        return allEndpointsSpec(issuer, audience, subject, null);
    }

    /**
     * Same preset with a {@code kid} header, matching the JWK-based
     * validation path where the public key is selected by key id.
     */
    public static TokenSpec allEndpointsSpec(String issuer, String audience, String subject, String keyId) {
        return TokenSpec.builder()
                .issuer(issuer)
                .audience(audience)
                .subject(subject)
                .scopes(ALL_ENDPOINT_SCOPES.toArray(String[]::new))
                .realmRoles(ALL_ENDPOINT_REALM_ROLES.toArray(String[]::new))
                .keyId(keyId)
                .ttl(ALL_ENDPOINTS_TTL)
                .build();
    }

    public static KeyPair generateKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(RSA_KEY_SIZE);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("RSA key pair generation is not supported", e);
        }
    }

    /**
     * Signs an RS256 token carrying the Keycloak claims the
     * {@code KeycloakJwtAuthenticationConverter} and the decoder validators
     * inspect: iss/aud/sub, iat/nbf/exp, jti, scope, realm_access and
     * resource_access.
     */
    public static String generateToken(RSAPrivateKey privateKey, TokenSpec spec) {
        Instant now = Instant.now();
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issuer(spec.issuer())
                .audience(spec.audience())
                .subject(spec.subject())
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(now))
                .notBeforeTime(Date.from(now))
                .expirationTime(Date.from(now.plus(spec.ttl())))
                .claim("scope", String.join(" ", spec.scopes()));
        // Caller-supplied claims first would let spec.claims() shadow the
        // registered claims above; applied here they can only add to, not
        // override, iss/aud/sub/scope — collisions on realm_access or
        // resource_access are still overwritten by the blocks below.
        spec.claims().forEach(claims::claim);
        if (!spec.realmRoles().isEmpty()) {
            claims.claim("realm_access", Map.of("roles", spec.realmRoles()));
        }
        if (!spec.clientRoles().isEmpty()) {
            Map<String, Object> resourceAccess = new LinkedHashMap<>();
            spec.clientRoles().forEach((client, roles) ->
                    resourceAccess.put(client, Map.of("roles", roles)));
            claims.claim("resource_access", resourceAccess);
        }

        JWSHeader.Builder header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                .type(new JOSEObjectType(spec.tokenType()));
        if (spec.keyId() != null) {
            header.keyID(spec.keyId());
        }

        try {
            SignedJWT jwt = new SignedJWT(header.build(), claims.build());
            jwt.sign(new RSASSASigner(privateKey));
            return jwt.serialize();
        } catch (com.nimbusds.jose.JOSEException e) {
            throw new IllegalStateException("Failed to sign JWT", e);
        }
    }

    /**
     * Public half of the signing key as a JWK — safe to expose through a local
     * JWKS endpoint; never carries private material.
     */
    public static RSAKey toPublicJwk(RSAPublicKey publicKey, String keyId) {
        return new RSAKey.Builder(publicKey)
                .keyID(keyId)
                .build()
                .toPublicJWK();
    }

    /**
     * Decoder that verifies signatures against the given key and applies the
     * same timestamp/issuer/audience/subject/expiry/typ validators the service
     * enforces in production.
     */
    public static JwtDecoder localJwtDecoder(RSAPublicKey publicKey, String issuer, String audience) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(publicKey).build();
        decoder.setJwtValidator(jwtValidators(issuer, audience));
        return decoder;
    }

    /**
     * Claims needed to mint one token. Issuer, audience and subject are
     * required; TTL defaults to five hours and the typ header to
     * {@code at+jwt} (or {@code JWT}).
     */
    public record TokenSpec(
            String issuer,
            String audience,
            String subject,
            List<String> scopes,
            List<String> realmRoles,
            Map<String, List<String>> clientRoles,
            Map<String, Object> claims,
            String keyId,
            String tokenType,
            Duration ttl) {

        public TokenSpec {
            Objects.requireNonNull(issuer, "issuer");
            Objects.requireNonNull(audience, "audience");
            Objects.requireNonNull(subject, "subject");
            scopes = List.copyOf(scopes);
            realmRoles = List.copyOf(realmRoles);
            Map<String, List<String>> clientRolesCopy = new LinkedHashMap<>();
            clientRoles.forEach((client, roles) ->
                    clientRolesCopy.put(client, List.copyOf(roles)));
            clientRoles = Map.copyOf(clientRolesCopy);
            // Arbitrary extra claims (e.g. tenant_id) copied defensively.
            claims = Map.copyOf(claims);
            Objects.requireNonNull(tokenType, "tokenType");
            if (!SUPPORTED_TOKEN_TYPES.contains(tokenType)) {
                throw new IllegalArgumentException(
                        "tokenType must be one of " + SUPPORTED_TOKEN_TYPES);
            }
            Objects.requireNonNull(ttl, "ttl");
        }

        public static Builder builder() {
            return new Builder();
        }

        public static final class Builder {
            private String issuer;
            private String audience;
            private String subject;
            private final List<String> scopes = new ArrayList<>();
            private final List<String> realmRoles = new ArrayList<>();
            private final Map<String, List<String>> clientRoles = new LinkedHashMap<>();
            private final Map<String, Object> claims = new LinkedHashMap<>();
            private String keyId;
            private String tokenType = DEFAULT_TOKEN_TYPE;
            private Duration ttl = DEFAULT_TTL;

            private Builder() {
            }

            public Builder issuer(String issuer) {
                this.issuer = issuer;
                return this;
            }

            public Builder audience(String audience) {
                this.audience = audience;
                return this;
            }

            public Builder subject(String subject) {
                this.subject = subject;
                return this;
            }

            public Builder scopes(String... scopes) {
                this.scopes.addAll(List.of(scopes));
                return this;
            }

            public Builder realmRoles(String... roles) {
                this.realmRoles.addAll(List.of(roles));
                return this;
            }

            public Builder clientRoles(String clientId, String... roles) {
                this.clientRoles.computeIfAbsent(clientId, key -> new ArrayList<>())
                        .addAll(List.of(roles));
                return this;
            }

            /**
             * Adds one arbitrary claim (e.g. {@code tenant_id}). Values must
             * be JSON-serializable by Nimbus (String, Number, Boolean, Map,
             * List, Date).
             */
            public Builder claim(String name, Object value) {
                this.claims.put(Objects.requireNonNull(name, "claim name"), value);
                return this;
            }

            public Builder claims(Map<String, Object> claims) {
                this.claims.putAll(claims);
                return this;
            }

            public Builder keyId(String keyId) {
                this.keyId = keyId;
                return this;
            }

            public Builder tokenType(String tokenType) {
                this.tokenType = tokenType;
                return this;
            }

            public Builder ttl(Duration ttl) {
                this.ttl = ttl;
                return this;
            }

            public TokenSpec build() {
                return new TokenSpec(issuer, audience, subject, scopes, realmRoles,
                        clientRoles, claims, keyId, tokenType, ttl);
            }
        }
    }
}
