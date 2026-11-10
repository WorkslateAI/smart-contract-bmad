package ai.generalcontracts.startup;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Keeps the committed Keycloak realm export
 * ({@code Workslate-PKI/scripts/workslate-realm.json}) in sync with the
 * security policy the application enforces: realm name, resource-server
 * client, audience mapper, realm roles, and the client scopes that back the
 * {@code SCOPE_*} route matchers in {@code SecurityConfiguration}.
 */
class WorkslateRealmConsistencyTest {

    private static final Path REALM_EXPORT =
            Path.of("..", "..", "Workslate-PKI", "scripts", "workslate-realm.json");

    private static final String EXPECTED_REALM = "workslate";
    private static final String EXPECTED_CLIENT = "workslate-api";
    private static final List<String> EXPECTED_ROLES = List.of("user", "admin");
    private static final List<String> REQUIRED_SCOPES =
            List.of("ORDER_READ", "ORDER_WRITE", "CHAIN_STATUS_READ", "OPS_READ");

    @Test
    void realmExportExistsAndMatchesTheEnforcedPolicy() throws IOException {
        Path realmFile = resolveRealmFileOrSkip();

        JsonNode realm;
        try (InputStream in = Files.newInputStream(realmFile)) {
            realm = new ObjectMapper().readTree(in);
        }

        assertThat(realm.get("realm").asText()).isEqualTo(EXPECTED_REALM);

        JsonNode client = StreamSupport
                .stream(realm.get("clients").spliterator(), false)
                .filter(c -> EXPECTED_CLIENT.equals(c.get("clientId").asText()))
                .findFirst()
                .orElseThrow(() -> new AssertionError(
                        "realm export is missing the " + EXPECTED_CLIENT + " client"));

        // The audience mapper is what puts workslate-api into `aud` — without
        // it, production tokens fail the audience validator.
        assertThat(StreamSupport
                .stream(client.get("protocolMappers").spliterator(), false)
                .filter(m -> "oidc-audience-mapper".equals(m.get("protocolMapper").asText()))
                .anyMatch(m -> EXPECTED_CLIENT.equals(
                        m.get("config").get("included.client.audience").asText())))
                .as("realm export must include an audience mapper for " + EXPECTED_CLIENT)
                .isTrue();

        List<String> realmRoles = StreamSupport
                .stream(realm.get("roles").get("realm").spliterator(), false)
                .map(r -> r.get("name").asText())
                .toList();
        assertThat(realmRoles).containsAll(EXPECTED_ROLES);

        List<String> scopeNames = StreamSupport
                .stream(realm.get("clientScopes").spliterator(), false)
                .map(s -> s.get("name").asText())
                .toList();
        assertThat(scopeNames).containsAll(REQUIRED_SCOPES);
    }

    @Test
    void realmExportContainsNoRealSecrets() throws IOException {
        Path realmFile = resolveRealmFileOrSkip();
        String content = Files.readString(realmFile);

        assertThat(content)
                .as("realm export must not commit a real client secret")
                .contains("\"secret\": \"REPLACE_WITH_GENERATED_SECRET\"")
                .doesNotContainPattern("BEGIN [A-Z ]*PRIVATE KEY");
    }

    private static Path resolveRealmFileOrSkip() {
        Path realmFile = REALM_EXPORT.normalize();
        if (!Files.exists(realmFile)) {
            realmFile = Path.of("Workslate-PKI", "scripts", "workslate-realm.json");
        }
        Assumptions.assumeTrue(
                Files.exists(realmFile),
                "realm export is generated locally and is not committed in CI");
        return realmFile;
    }
}
