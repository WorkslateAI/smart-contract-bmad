package ai.generalcontracts.startup.config;

import ai.generalcontracts.startup.util.JwtTokenUtility;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Story 5.10: proves the resource server's JWK-set validation path —
 * {@link SecurityConfiguration#buildNimbusDecoder} with a {@code jwk-set-uri} —
 * resolves signing keys by {@code kid}, rejects every malformed/forged token
 * class, fails closed when the JWK endpoint is down, and picks up rotated keys
 * without redeployment. The JWKS document is served by an in-process HTTP
 * server; the private key never leaves the test JVM.
 */
class JwkSetUriValidationTest {

    private static final String ISSUER = "http://localhost:7090/realms/workslate";
    private static final String AUDIENCE = "workslate-api";
    private static final String SUBJECT = "jwk-test-subject";
    private static final String KEY_ID = "realm-key-1";
    private static final String ROTATED_KEY_ID = "realm-key-2";

    private static KeyPair keyPair;
    private static KeyPair rotatedKeyPair;
    private static KeyPair foreignKeyPair;
    private static NimbusJwtDecoder decoder;
    private static HttpServer jwksServer;
    private static String jwkSetUri;

    // The published JWK set is mutable so the rotation test can swap the
    // served document the way a realm re-publishes its keys.
    private static final AtomicReference<JWKSet> PUBLISHED = new AtomicReference<>();

    @BeforeAll
    static void setUp() throws IOException {
        keyPair = JwtTokenUtility.generateKeyPair();
        rotatedKeyPair = JwtTokenUtility.generateKeyPair();
        foreignKeyPair = JwtTokenUtility.generateKeyPair();
        PUBLISHED.set(new JWKSet(List.of(
                JwtTokenUtility.toPublicJwk((RSAPublicKey) keyPair.getPublic(), KEY_ID))));

        jwksServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        jwksServer.createContext("/jwks", exchange -> {
            byte[] body = PUBLISHED.get().toString(false).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });
        jwksServer.start();

        jwkSetUri = "http://127.0.0.1:" + jwksServer.getAddress().getPort() + "/jwks";
        decoder = SecurityConfiguration.buildNimbusDecoder(ISSUER, jwkSetUri, AUDIENCE);
    }

    @AfterAll
    static void tearDown() {
        if (jwksServer != null) {
            jwksServer.stop(0);
        }
    }

    @Test
    void validTokenWithKnownKidAuthenticates() {
        String token = JwtTokenUtility.generateToken(
                (RSAPrivateKey) keyPair.getPrivate(), spec().keyId(KEY_ID).build());

        Jwt jwt = decoder.decode(token);

        assertThat(jwt.getSubject()).isEqualTo(SUBJECT);
        assertThat(jwt.getIssuer().toString()).isEqualTo(ISSUER);
        assertThat(jwt.getAudience()).containsExactly(AUDIENCE);
        assertThat(jwt.getHeaders().get("kid")).isEqualTo(KEY_ID);
    }

    @Test
    void tokenSignedByAnUnpublishedKeyIsRejected() {
        // A forger who knows the kid but not the private key.
        String token = JwtTokenUtility.generateToken(
                (RSAPrivateKey) foreignKeyPair.getPrivate(), spec().keyId(KEY_ID).build());

        assertThatThrownBy(() -> decoder.decode(token))
                .isInstanceOf(BadJwtException.class);
    }

    @Test
    void tokenWithUnknownKidIsRejected() {
        String token = JwtTokenUtility.generateToken(
                (RSAPrivateKey) keyPair.getPrivate(), spec().keyId("not-a-published-kid").build());

        assertThatThrownBy(() -> decoder.decode(token))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void tamperedSignatureIsRejected() {
        String token = JwtTokenUtility.generateToken(
                (RSAPrivateKey) keyPair.getPrivate(), spec().keyId(KEY_ID).build());
        String[] parts = token.split("\\.");
        String tampered = parts[0] + "." + parts[1] + ".AAAA";

        assertThatThrownBy(() -> decoder.decode(tampered))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void expiredTokenIsRejected() {
        String token = JwtTokenUtility.generateToken(
                (RSAPrivateKey) keyPair.getPrivate(),
                spec().keyId(KEY_ID).ttl(java.time.Duration.ofMinutes(-5)).build());

        assertThatThrownBy(() -> decoder.decode(token))
                .isInstanceOf(BadJwtException.class);
    }

    @Test
    void notYetValidTokenIsRejected() {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .subject(SUBJECT)
                .issueTime(Date.from(Instant.now()))
                .notBeforeTime(Date.from(Instant.now().plusSeconds(3600)))
                .expirationTime(Date.from(Instant.now().plusSeconds(7200)))
                .claim("scope", "")
                .build();
        String token = sign(claims, KEY_ID);

        assertThatThrownBy(() -> decoder.decode(token))
                .isInstanceOf(BadJwtException.class);
    }

    @Test
    void unsignedTokenIsRejected() {
        String unsigned = new PlainJWT(new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .subject(SUBJECT)
                .expirationTime(Date.from(Instant.now().plusSeconds(300)))
                .build()).serialize();

        assertThatThrownBy(() -> decoder.decode(unsigned))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void unsupportedAlgorithmIsRejected() throws Exception {
        // HS256 is symmetric — the realm only publishes RSA keys.
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .subject(SUBJECT)
                .expirationTime(Date.from(Instant.now().plusSeconds(300)))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(new byte[32]));

        assertThatThrownBy(() -> decoder.decode(jwt.serialize()))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void wrongIssuerIsRejected() {
        String token = JwtTokenUtility.generateToken(
                (RSAPrivateKey) keyPair.getPrivate(),
                JwtTokenUtility.TokenSpec.builder()
                        .issuer("https://other-realm.example.invalid/")
                        .audience(AUDIENCE)
                        .subject(SUBJECT)
                        .keyId(KEY_ID)
                        .build());

        assertThatThrownBy(() -> decoder.decode(token))
                .isInstanceOf(BadJwtException.class);
    }

    @Test
    void wrongAudienceIsRejected() {
        String token = JwtTokenUtility.generateToken(
                (RSAPrivateKey) keyPair.getPrivate(),
                JwtTokenUtility.TokenSpec.builder()
                        .issuer(ISSUER)
                        .audience("other-api")
                        .subject(SUBJECT)
                        .keyId(KEY_ID)
                        .build());

        assertThatThrownBy(() -> decoder.decode(token))
                .isInstanceOf(BadJwtException.class);
    }

    @Test
    void unavailableJwkEndpointFailsClosed() {
        NimbusJwtDecoder offline = SecurityConfiguration.buildNimbusDecoder(
                ISSUER, "http://127.0.0.1:1/jwks", AUDIENCE);
        String token = JwtTokenUtility.generateToken(
                (RSAPrivateKey) keyPair.getPrivate(), spec().keyId(KEY_ID).build());

        assertThatThrownBy(() -> offline.decode(token))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void rotatedKeyIsAcceptedWithoutDecoderRestart() {
        String rotatedToken = JwtTokenUtility.generateToken(
                (RSAPrivateKey) rotatedKeyPair.getPrivate(),
                spec().keyId(ROTATED_KEY_ID).build());

        // Before the realm publishes the new key, the unknown kid is rejected.
        assertThatThrownBy(() -> decoder.decode(rotatedToken))
                .isInstanceOf(JwtException.class);

        // Key rotation: the realm republishes its JWK set containing both keys.
        PUBLISHED.set(new JWKSet(List.of(
                JwtTokenUtility.toPublicJwk((RSAPublicKey) keyPair.getPublic(), KEY_ID),
                JwtTokenUtility.toPublicJwk((RSAPublicKey) rotatedKeyPair.getPublic(), ROTATED_KEY_ID))));

        // The same decoder instance refetches the set on the unknown kid.
        Jwt jwt = decoder.decode(rotatedToken);
        assertThat(jwt.getSubject()).isEqualTo(SUBJECT);

        // The retiring key still validates during the overlap window.
        String oldToken = JwtTokenUtility.generateToken(
                (RSAPrivateKey) keyPair.getPrivate(), spec().keyId(KEY_ID).build());
        assertThat(decoder.decode(oldToken).getSubject()).isEqualTo(SUBJECT);
    }

    private static JwtTokenUtility.TokenSpec.Builder spec() {
        return JwtTokenUtility.TokenSpec.builder()
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .subject(SUBJECT);
    }

    private static String sign(JWTClaimsSet claims, String keyId) {
        try {
            SignedJWT jwt = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.RS256)
                            .keyID(keyId)
                            .type(com.nimbusds.jose.JOSEObjectType.JWT)
                            .build(),
                    claims);
            jwt.sign(new com.nimbusds.jose.crypto.RSASSASigner(
                    (RSAPrivateKey) keyPair.getPrivate()));
            return jwt.serialize();
        } catch (com.nimbusds.jose.JOSEException e) {
            throw new AssertionError("Failed to sign test token", e);
        }
    }
}
