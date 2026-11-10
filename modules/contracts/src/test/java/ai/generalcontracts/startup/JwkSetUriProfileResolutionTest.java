package ai.generalcontracts.startup;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.boot.env.YamlPropertySourceLoader;

import java.io.IOException;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Story 5.10, AC 1: every profile resolves a JWK Set URI — derived from the
 * issuer's standard Keycloak endpoint or overridden by
 * {@code KEYCLOAK_JWK_SET_URI} — so signature validation selects the signing
 * key by the token's {@code kid} everywhere.
 *
 * <p>Resolution is tested at the environment level (YAML property sources +
 * simulated env vars) rather than by booting a context, so the {@code prod}
 * profile can be covered without satisfying its other required settings.
 */
class JwkSetUriProfileResolutionTest {

    private static final String JWK_SET_URI =
            "spring.security.oauth2.resourceserver.jwt.jwk-set-uri";
    private static final String ISSUER_URI =
            "spring.security.oauth2.resourceserver.jwt.issuer-uri";

    private static final String LOCAL_KEYCLOAK =
            "http://localhost:7090/realms/workslate";
    private static final String TEST_KEYCLOAK =
            "https://keycloak.test.invalid/realms/workslate";
    private static final String JWKS_SUFFIX = "/protocol/openid-connect/certs";

    @Test
    void bareLaunchResolvesJwkSetUriFromTheDefaultIssuer() throws IOException {
        StandardEnvironment env = environmentFor(null, Map.of());

        assertThat(env.getProperty(JWK_SET_URI))
                .isEqualTo(LOCAL_KEYCLOAK + JWKS_SUFFIX);
    }

    @Test
    void localProfileResolvesJwkSetUriFromTheIssuer() throws IOException {
        StandardEnvironment env = environmentFor("application-local.yaml", Map.of());

        assertThat(env.getProperty(ISSUER_URI)).isEqualTo(LOCAL_KEYCLOAK);
        assertThat(env.getProperty(JWK_SET_URI))
                .isEqualTo(LOCAL_KEYCLOAK + JWKS_SUFFIX);
    }

    @Test
    void testProfileResolvesJwkSetUriFromTheIssuer() throws IOException {
        StandardEnvironment env = environmentFor("application-test.yaml", Map.of());

        assertThat(env.getProperty(ISSUER_URI)).isEqualTo(TEST_KEYCLOAK);
        assertThat(env.getProperty(JWK_SET_URI))
                .isEqualTo(TEST_KEYCLOAK + JWKS_SUFFIX);
    }

    @Test
    void prodProfileDerivesJwkSetUriFromTheConfiguredIssuer() throws IOException {
        StandardEnvironment env = environmentFor("application-prod.yaml",
                Map.of("KEYCLOAK_ISSUER_URI", "https://sso.example.com/realms/workslate"));

        assertThat(env.getProperty(JWK_SET_URI))
                .isEqualTo("https://sso.example.com/realms/workslate" + JWKS_SUFFIX);
    }

    @Test
    void jwkSetUriEnvVarOverridesTheDerivedEndpoint() throws IOException {
        StandardEnvironment env = environmentFor("application-prod.yaml",
                Map.of(
                        "KEYCLOAK_ISSUER_URI", "https://sso.example.com/realms/workslate",
                        "KEYCLOAK_JWK_SET_URI", "https://keycloak.internal/jwks.json"));

        assertThat(env.getProperty(JWK_SET_URI))
                .isEqualTo("https://keycloak.internal/jwks.json");
    }

    /**
     * Loads the base YAML plus an optional profile YAML into a bare
     * environment, mirroring Spring Boot's precedence (env vars > profile
     * document > base document) without activating profiles or booting a
     * context.
     */
    private static StandardEnvironment environmentFor(
            String profileFile, Map<String, Object> envVars) throws IOException {
        StandardEnvironment env = new StandardEnvironment();
        YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
        for (PropertySource<?> source : loader.load(
                "application", new ClassPathResource("application.yaml"))) {
            env.getPropertySources().addLast(source);
        }
        if (profileFile != null) {
            for (PropertySource<?> source : loader.load(
                    "profile", new ClassPathResource(profileFile))) {
                env.getPropertySources().addFirst(source);
            }
        }
        env.getPropertySources().addFirst(new MapPropertySource("env", envVars));
        return env;
    }
}
