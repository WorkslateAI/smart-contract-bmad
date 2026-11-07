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

import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static ai.generalcontracts.startup.util.JWTDecode.jwtValidators;

/**
 * Generates RS256-signed JWTs that satisfy every check enforced by
 * {@link SecurityConfiguration}'s resource-server setup and
 * {@link JWTDecode#jwtValidators}:
 * <ul>
 *   <li>{@code iss} matches the configured issuer (JwtIssuerValidator)</li>
 *   <li>{@code aud} contains the configured audience</li>
 *   <li>{@code sub} is non-blank and becomes the principal (principalClaimName = "sub")</li>
 *   <li>{@code iat}/{@code exp} are present and valid (JwtTimestampValidator)</li>
 *   <li>{@code typ} header is {@code at+jwt} or {@code JWT}</li>
 *   <li>{@code scope} entries become {@code SCOPE_*} authorities via the default
 *       JwtGrantedAuthoritiesConverter (e.g. {@code OPS_READ} grants {@code SCOPE_OPS_READ})</li>
 *   <li>Signature verifies against the RSA public key exposed by the issuer's JWKS</li>
 * </ul>
 */
final class JwtTokenUtility {

    private JwtTokenUtility() {
    }

    /**
     * Specification for a token to generate.
     *
     * @param issuer    required {@code iss} value (must equal app.security.jwt.issuer)
     * @param audience  required {@code aud} entry (must equal app.security.jwt.audience)
     * @param subject   required {@code sub} value; used as the authentication principal
     * @param scopes    entries placed in the space-delimited {@code scope} claim;
     *                  each is exposed as a {@code SCOPE_<scope>} authority
     * @param ttl       token lifetime from {@code iat} to {@code exp}
     * @param keyId     optional {@code kid} header matching the issuer's JWK
     * @param tokenType {@code typ} header; must be {@code at+jwt} or {@code JWT}
     */
    public record TokenSpec(
            String issuer,
            String audience,
            String subject,
            List<String> scopes,
            Duration ttl,
            String keyId,
            String tokenType
    ) {
        public TokenSpec {
            Objects.requireNonNull(issuer, "issuer is required");
            Objects.requireNonNull(audience, "audience is required");
            Objects.requireNonNull(subject, "subject is required");
            scopes = scopes == null ? List.of() : List.copyOf(scopes);
            ttl = ttl == null ? Duration.ofMinutes(5) : ttl;
            tokenType = tokenType == null ? "at+jwt" : tokenType;
            if (!"at+jwt".equals(tokenType) && !"JWT".equals(tokenType)) {
                throw new IllegalArgumentException("tokenType must be 'at+jwt' or 'JWT'");
            }
        }

        public static Builder builder() {
            return new Builder();
        }

        public static final class Builder {
            private String issuer;
            private String audience;
            private String subject;
            private List<String> scopes = List.of();
            private Duration ttl = Duration.ofMinutes(5);
            private String keyId;
            private String tokenType = "at+jwt";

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

            public Builder scopes(List<String> scopes) {
                this.scopes = scopes;
                return this;
            }

            public Builder scopes(String... scopes) {
                this.scopes = List.of(scopes);
                return this;
            }

            public Builder ttl(Duration ttl) {
                this.ttl = ttl;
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

            public TokenSpec build() {
                return new TokenSpec(issuer, audience, subject, scopes, ttl, keyId, tokenType);
            }
        }
    }

    /**
     * Signs a JWT with the given RSA private key according to the spec.
     * The token passes all validators in {@link JWTDecode#jwtValidators} when the
     * matching public key is published in the issuer's JWKS document.
     */
    private static String generateToken(RSAPrivateKey privateKey, TokenSpec spec) {
        try {
            Instant now = Instant.now();
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer(spec.issuer())
                    .audience(spec.audience())
                    .subject(spec.subject())
                    .jwtID(UUID.randomUUID().toString())
                    .issueTime(Date.from(now))
                    .notBeforeTime(Date.from(now))
                    .expirationTime(Date.from(now.plus(spec.ttl())))
                    .claim("scope", String.join(" ", spec.scopes()))
                    .build();

            JWSHeader.Builder header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                    .type(new JOSEObjectType(spec.tokenType()));
            if (spec.keyId() != null && !spec.keyId().isBlank()) {
                header.keyID(spec.keyId());
            }

            SignedJWT signedJWT = new SignedJWT(header.build(), claims);
            signedJWT.sign(new RSASSASigner(privateKey));
            return signedJWT.serialize();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to sign JWT", e);
        }
    }

    /**
     * Generates a fresh RSA-2048 key pair suitable for development and tests.
     */
    private static KeyPair generateKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Failed to generate RSA key pair", e);
        }
    }

    /**
     * Builds the public JWK (with {@code kid}) that the issuer must publish in its
     * JWKS document so {@code NimbusJwtDecoder.withIssuerLocation} can verify tokens.
     */
    private static RSAKey toPublicJwk(RSAPublicKey publicKey, String keyId) {
        return new RSAKey.Builder(publicKey)
                .algorithm(JWSAlgorithm.RS256)
                .keyID(keyId)
                .build();
    }

    /**
     * Local {@link JwtDecoder} for tests: verifies the signature against the given
     * public key and applies the exact validator chain used in production
     * ({@link JWTDecode#jwtValidators}), instead of resolving keys from the issuer.
     */
    private static JwtDecoder localJwtDecoder(RSAPublicKey publicKey, String issuer, String audience) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(publicKey).build();
        decoder.setJwtValidator(jwtValidators(issuer, audience));
        return decoder;
    }
}
