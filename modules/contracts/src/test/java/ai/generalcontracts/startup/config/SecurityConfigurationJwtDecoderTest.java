package ai.generalcontracts.startup.config;

import ai.generalcontracts.startup.util.JWTDecode;
import ai.generalcontracts.startup.util.JwtTokenUtility;
import com.nimbusds.jose.jwk.JWKSet;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Covers the {@link SecurityConfiguration#jwtDecoder} bean wiring introduced
 * with the JWK-set validation delta: the non-prod composite decoder accepts
 * locally-minted tokens first and falls through to the realm's JWK Set URI,
 * while prod trusts the realm only. Also covers the dev-token logger's
 * {@code kid}-stamped token and the fail-closed blank-configuration path.
 */
@ExtendWith(OutputCaptureExtension.class)
class SecurityConfigurationJwtDecoderTest {

    private static final String ISSUER = "http://localhost:7090/realms/workslate";
    private static final String AUDIENCE = "workslate-api";
    private static final String SUBJECT = "decoder-wiring-subject";
    private static final String REALM_KEY_ID = "realm-key-1";
    private static final String DEV_KEY_ID = "workslate-local-dev";
    private static final String DEAD_JWK_URI = "http://127.0.0.1:1/jwks";

    private static KeyPair localKeyPair;
    private static KeyPair realmKeyPair;
    private static KeyPair foreignKeyPair;
    private static HttpServer jwksServer;
    private static String jwkSetUri;

    @BeforeAll
    static void setUp() throws IOException {
        localKeyPair = JwtTokenUtility.generateKeyPair();
        realmKeyPair = JwtTokenUtility.generateKeyPair();
        foreignKeyPair = JwtTokenUtility.generateKeyPair();

        JWKSet published = new JWKSet(List.of(
                JwtTokenUtility.toPublicJwk((RSAPublicKey) realmKeyPair.getPublic(), REALM_KEY_ID)));
        jwksServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        jwksServer.createContext("/jwks", exchange -> {
            byte[] body = published.toString(false).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });
        jwksServer.start();
        jwkSetUri = "http://127.0.0.1:" + jwksServer.getAddress().getPort() + "/jwks";
    }

    @AfterAll
    static void tearDown() {
        if (jwksServer != null) {
            jwksServer.stop(0);
        }
    }

    @Test
    void blankIssuerOrAudienceFailsClosed() {
        SecurityConfiguration config = configuration("local");
        String token = token(localKeyPair, REALM_KEY_ID);

        assertThatThrownBy(() -> config
                .jwtDecoder("", jwkSetUri, AUDIENCE, localKeyPair).decode(token))
                .isInstanceOf(BadJwtException.class)
                .hasMessageContaining("not configured");
        assertThatThrownBy(() -> config
                .jwtDecoder(ISSUER, jwkSetUri, "", localKeyPair).decode(token))
                .isInstanceOf(BadJwtException.class)
                .hasMessageContaining("not configured");
    }

    @Test
    void nonProdValidatesLocallyMintedTokenWithoutReachingTheRealm() {
        // Dead JWK URI proves the local trust anchor resolves the token itself.
        JwtDecoder decoder = configuration("local")
                .jwtDecoder(ISSUER, DEAD_JWK_URI, AUDIENCE, localKeyPair);

        Jwt jwt = decoder.decode(token(localKeyPair, DEV_KEY_ID));

        assertThat(jwt.getSubject()).isEqualTo(SUBJECT);
    }

    @Test
    void nonProdFallsThroughToJwkSetUriForRealmTokens() {
        JwtDecoder decoder = configuration("test")
                .jwtDecoder(ISSUER, jwkSetUri, AUDIENCE, localKeyPair);

        // Signed by the realm key: the local decoder rejects it, the composite
        // falls through, and the JWK-set decoder resolves the published kid.
        Jwt jwt = decoder.decode(token(realmKeyPair, REALM_KEY_ID));

        assertThat(jwt.getSubject()).isEqualTo(SUBJECT);
        assertThat(jwt.getHeaders().get("kid")).isEqualTo(REALM_KEY_ID);
    }

    @Test
    void nonProdRejectsTokenSignedByNeitherTrustAnchor() {
        JwtDecoder decoder = configuration("local")
                .jwtDecoder(ISSUER, jwkSetUri, AUDIENCE, localKeyPair);

        assertThatThrownBy(() -> decoder.decode(token(foreignKeyPair, REALM_KEY_ID)))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void prodRejectsLocallyMintedToken() {
        // Prod has no local trust anchor — a token signed by the instance's
        // own key pair can never authenticate there.
        JwtDecoder decoder = configuration("prod")
                .jwtDecoder(ISSUER, jwkSetUri, AUDIENCE, localKeyPair);

        assertThatThrownBy(() -> decoder.decode(token(localKeyPair, DEV_KEY_ID)))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void prodValidatesRealmTokenThroughJwkSetUri() {
        JwtDecoder decoder = configuration("prod")
                .jwtDecoder(ISSUER, jwkSetUri, AUDIENCE, localKeyPair);

        Jwt jwt = decoder.decode(token(realmKeyPair, REALM_KEY_ID));

        assertThat(jwt.getSubject()).isEqualTo(SUBJECT);
    }

    @Test
    void devTokenLoggerMintsKidStampedTokenForNonProd(CapturedOutput output) throws Exception {
        SecurityConfiguration config = configuration("local");
        ApplicationRunner runner =
                config.localDevTokenLogger(localKeyPair, ISSUER, AUDIENCE);

        runner.run(new DefaultApplicationArguments());

        String line = output.getOut().lines()
                .filter(l -> l.contains("Local development JWT"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("dev token was not logged"));
        String token = line.substring(line.lastIndexOf(": ") + 2).trim();

        Jwt decoded = JwtTokenUtility
                .localJwtDecoder((RSAPublicKey) localKeyPair.getPublic(), ISSUER, AUDIENCE)
                .decode(token);
        assertThat(decoded.getHeaders().get("kid")).isEqualTo(DEV_KEY_ID);
        assertThat(decoded.getSubject()).isEqualTo("local-dev-all-endpoints");
    }

    @Test
    void devTokenLoggerDoesNotMintInProd(CapturedOutput output) throws Exception {
        SecurityConfiguration config = configuration("prod");
        ApplicationRunner runner =
                config.localDevTokenLogger(localKeyPair, ISSUER, AUDIENCE);

        runner.run(new DefaultApplicationArguments());

        assertThat(output.getOut()).doesNotContain("Local development JWT");
    }

    @Test
    void devTokenLoggerSkipsWhenJwtValidationIsUnconfigured(CapturedOutput output)
            throws Exception {
        SecurityConfiguration config = configuration("local");
        ApplicationRunner runner = config.localDevTokenLogger(localKeyPair, "", AUDIENCE);

        runner.run(new DefaultApplicationArguments());

        assertThat(output.getOut()).doesNotContain("Local development JWT");
    }

    @Test
    void localJwtKeyPairIsAnRsaPair() {
        KeyPair pair = configuration("local").localJwtKeyPair();

        assertThat(pair.getPrivate()).isInstanceOf(RSAPrivateKey.class);
        assertThat(pair.getPublic()).isInstanceOf(RSAPublicKey.class);
    }

    private static SecurityConfiguration configuration(String activeProfile) {
        SecurityConfiguration config =
                new SecurityConfiguration(new JWTDecode(), new ConfigProperties(), null);
        ReflectionTestUtils.setField(config, "activeProfile", activeProfile);
        return config;
    }

    private static String token(KeyPair keyPair, String keyId) {
        return JwtTokenUtility.generateToken(
                (RSAPrivateKey) keyPair.getPrivate(),
                JwtTokenUtility.TokenSpec.builder()
                        .issuer(ISSUER)
                        .audience(AUDIENCE)
                        .subject(SUBJECT)
                        .keyId(keyId)
                        .build());
    }
}
