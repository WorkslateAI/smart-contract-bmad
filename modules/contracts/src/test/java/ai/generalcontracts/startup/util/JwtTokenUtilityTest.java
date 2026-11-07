package ai.generalcontracts.startup.util;

import com.nimbusds.jose.jwk.RSAKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.security.KeyPair;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtTokenUtilityTest {
    private static final String ISSUER = "https://issuer.example.invalid/";
    private static final String AUDIENCE = "contracts-api";
    private static final String SUBJECT = "ops-user@example.com";

    private KeyPair keyPair;
    private JwtDecoder decoder;

    @BeforeEach
    void setUp() {
        keyPair = generateKeyPair();
        decoder = localJwtDecoder(
                (RSAPublicKey) keyPair.getPublic(), ISSUER, AUDIENCE);
    }

    @Test
    void generatedTokenPassesTheFullValidatorChain() {
        String token = generateToken(
                (RSAPrivateKey) keyPair.getPrivate(),
                JwtTokenUtility.TokenSpec.builder()
                        .issuer(ISSUER)
                        .audience(AUDIENCE)
                        .subject(SUBJECT)
                        .scopes("OPS_READ", "ORDER_READ")
                        .keyId("test-key-1")
                        .build());

        Jwt jwt = decoder.decode(token);

        assertThat(jwt.getTokenValue()).isEqualTo(token);
        assertThat(jwt.getIssuer().toString()).isEqualTo(ISSUER);
        assertThat(jwt.getAudience()).containsExactly(AUDIENCE);
        assertThat(jwt.getSubject()).isEqualTo(SUBJECT);
        assertThat(jwt.getId()).isNotBlank();
        assertThat(jwt.getIssuedAt()).isNotNull();
        assertThat(jwt.getNotBefore()).isNotNull();
        assertThat(jwt.getExpiresAt()).isAfter(jwt.getIssuedAt());
        assertThat(jwt.getHeaders().get("typ")).isEqualTo("at+jwt");
        assertThat(jwt.getHeaders().get("kid")).isEqualTo("test-key-1");
        assertThat(jwt.getHeaders().get("alg")).isEqualTo("RS256");
        assertThat(jwt.getClaimAsString("scope")).isEqualTo("OPS_READ ORDER_READ");
    }

    @Test
    void generatedTokenConvertsToAnAuthenticatedJwtAuthenticationToken() {
        String token = generateToken(
                (RSAPrivateKey) keyPair.getPrivate(),
                JwtTokenUtility.TokenSpec.builder()
                        .issuer(ISSUER)
                        .audience(AUDIENCE)
                        .subject(SUBJECT)
                        .scopes("OPS_READ", "ORDER_WRITE")
                        .build());
        Jwt jwt = decoder.decode(token);

        Converter<Jwt, ? extends AbstractAuthenticationToken> converter =
                new JWTDecode().jwtAuthenticationConverter();
        AbstractAuthenticationToken authentication = converter.convert(jwt);

        assertThat(authentication).isInstanceOf(JwtAuthenticationToken.class);
        assertThat(authentication.isAuthenticated()).isTrue();
        assertThat(authentication.getName()).isEqualTo(SUBJECT);
        // Spring Security 7 also grants a FACTOR_BEARER authority; the scope-derived
        // authorities are what SecurityConfiguration's audited() matchers check.
        assertThat(authentication.getAuthorities())
                .contains(new SimpleGrantedAuthority("SCOPE_OPS_READ"),
                        new SimpleGrantedAuthority("SCOPE_ORDER_WRITE"));
    }

    @Test
    void jwtTokenTypeHeaderIsAccepted() {
        String token = generateToken(
                (RSAPrivateKey) keyPair.getPrivate(),
                JwtTokenUtility.TokenSpec.builder()
                        .issuer(ISSUER)
                        .audience(AUDIENCE)
                        .subject(SUBJECT)
                        .tokenType("JWT")
                        .build());

        Jwt jwt = decoder.decode(token);

        assertThat(jwt.getHeaders().get("typ")).isEqualTo("JWT");
    }

    @Test
    void tokenExpiresAfterTheConfiguredTtl() {
        Duration ttl = Duration.ofMinutes(2);
        String token = generateToken(
                (RSAPrivateKey) keyPair.getPrivate(),
                JwtTokenUtility.TokenSpec.builder()
                        .issuer(ISSUER)
                        .audience(AUDIENCE)
                        .subject(SUBJECT)
                        .ttl(ttl)
                        .build());

        Jwt jwt = decoder.decode(token);

        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt()))
                .isEqualTo(ttl);
    }

    @Test
    void wrongIssuerIsRejected() {
        String token = generateToken(
                (RSAPrivateKey) keyPair.getPrivate(),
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
        String token = generateToken(
                (RSAPrivateKey) keyPair.getPrivate(),
                JwtTokenUtility.TokenSpec.builder()
                        .issuer(ISSUER)
                        .audience("other-api")
                        .subject(SUBJECT)
                        .build());

        assertThatThrownBy(() -> decoder.decode(token))
                .isInstanceOf(BadJwtException.class);
    }

    @Test
    void tokenSignedWithADifferentKeyIsRejected() {
        KeyPair otherKeyPair = generateKeyPair();
        String token = generateToken(
                (RSAPrivateKey) otherKeyPair.getPrivate(),
                JwtTokenUtility.TokenSpec.builder()
                        .issuer(ISSUER)
                        .audience(AUDIENCE)
                        .subject(SUBJECT)
                        .build());

        assertThatThrownBy(() -> decoder.decode(token))
                .isInstanceOf(BadJwtException.class);
    }

    @Test
    void tamperedTokenIsRejected() {
        String token = generateToken(
                (RSAPrivateKey) keyPair.getPrivate(),
                JwtTokenUtility.TokenSpec.builder()
                        .issuer(ISSUER)
                        .audience(AUDIENCE)
                        .subject(SUBJECT)
                        .build());
        String[] parts = token.split("\\.");
        String tampered = parts[0] + "." + parts[1] + ".AAAA";

        assertThatThrownBy(() -> decoder.decode(tampered))
                .isInstanceOf(BadJwtException.class);
    }

    @Test
    void tokenSpecRejectsMissingRequiredClaims() {
        JwtTokenUtility.TokenSpec.Builder builder = JwtTokenUtility.TokenSpec.builder()
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .subject(SUBJECT);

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
        assertThat(builder.build()).isNotNull();
    }

    @Test
    void tokenSpecRejectsUnsupportedTokenType() {
        assertThatThrownBy(() -> JwtTokenUtility.TokenSpec.builder()
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .subject(SUBJECT)
                .tokenType("id+jwt")
                .build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("tokenType");
    }

    @Test
    void tokenSpecDefaultsToFiveMinuteTtlAndAtJwtType() {
        JwtTokenUtility.TokenSpec spec = JwtTokenUtility.TokenSpec.builder()
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .subject(SUBJECT)
                .build();

        assertThat(spec.ttl()).isEqualTo(Duration.ofMinutes(5));
        assertThat(spec.tokenType()).isEqualTo("at+jwt");
        assertThat(spec.scopes()).isEmpty();
        assertThat(spec.keyId()).isNull();
    }

    @Test
    void generatedKeyPairIsRsa2048() {
        KeyPair pair = generateKeyPair();

        assertThat(pair.getPrivate()).isInstanceOf(RSAPrivateKey.class);
        assertThat(((RSAPublicKey) pair.getPublic()).getModulus().bitLength())
                .isGreaterThanOrEqualTo(2048);
    }

    @Test
    void publicJwkContainsOnlyPublicMaterial() throws Exception {
        RSAKey jwk = toPublicJwk((RSAPublicKey) keyPair.getPublic(), "kid-1");

        assertThat(jwk.getKeyID()).isEqualTo("kid-1");
        assertThat(jwk.isPrivate()).isFalse();
        assertThat(jwk.toRSAPublicKey().getModulus())
                .isEqualTo(((RSAPublicKey) keyPair.getPublic()).getModulus());
    }

    @Test
    void generatedTokensAreUniquePerCall() {
        JwtTokenUtility.TokenSpec spec = JwtTokenUtility.TokenSpec.builder()
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .subject(SUBJECT)
                .build();
        RSAPrivateKey privateKey = (RSAPrivateKey) keyPair.getPrivate();

        String first = generateToken(privateKey, spec);
        String second = generateToken(privateKey, spec);

        assertThat(first).isNotEqualTo(second);
        assertThat(decoder.decode(first).getId())
                .isNotEqualTo(decoder.decode(second).getId());
    }

    @Test
    void emptyScopeListProducesAnEmptyScopeClaim() {
        String token = generateToken(
                (RSAPrivateKey) keyPair.getPrivate(),
                JwtTokenUtility.TokenSpec.builder()
                        .issuer(ISSUER)
                        .audience(AUDIENCE)
                        .subject(SUBJECT)
                        .build());

        Jwt jwt = decoder.decode(token);
        AbstractAuthenticationToken authentication =
                new JWTDecode().jwtAuthenticationConverter().convert(jwt);

        assertThat(jwt.getClaimAsString("scope")).isEmpty();
        assertThat(authentication.getAuthorities())
                .extracting(a -> a.getAuthority())
                .noneMatch(a -> a.startsWith("SCOPE_"));
    }

    private static KeyPair generateKeyPair() {
        return invokeUtilityMethod("generateKeyPair", new Class<?>[0]);
    }

    private static String generateToken(RSAPrivateKey privateKey,
            JwtTokenUtility.TokenSpec spec) {
        return invokeUtilityMethod("generateToken",
                new Class<?>[] {RSAPrivateKey.class, JwtTokenUtility.TokenSpec.class},
                privateKey, spec);
    }

    private static RSAKey toPublicJwk(RSAPublicKey publicKey, String keyId) {
        return invokeUtilityMethod("toPublicJwk",
                new Class<?>[] {RSAPublicKey.class, String.class},
                publicKey, keyId);
    }

    private static JwtDecoder localJwtDecoder(RSAPublicKey publicKey, String issuer,
            String audience) {
        return invokeUtilityMethod("localJwtDecoder",
                new Class<?>[] {RSAPublicKey.class, String.class, String.class},
                publicKey, issuer, audience);
    }

    @SuppressWarnings("unchecked")
    private static <T> T invokeUtilityMethod(String methodName,
            Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = JwtTokenUtility.class
                    .getDeclaredMethod(methodName, parameterTypes);
            method.setAccessible(true);
            return (T) method.invoke(null, arguments);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new AssertionError("Unexpected checked exception from " + methodName, cause);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Cannot reflectively invoke " + methodName, e);
        }
    }
}
