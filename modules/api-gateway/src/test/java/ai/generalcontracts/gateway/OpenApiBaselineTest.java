package ai.generalcontracts.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

/**
 * Contract-drift guard: boots the gateway surface against stub delegates,
 * fetches /v3/api-docs, normalizes the JSON (sorted fields) and compares it
 * against the committed baseline in
 * src/test/resources/openapi-baseline.json. Any change to the published
 * contract — paths, methods, parameters, schemas, security — fails the test,
 * so contract changes are always intentional.
 *
 * Regenerate the baseline after a deliberate contract change:
 *   ./gradlew :modules:api-gateway:test -Dopenapi.baseline.update=true
 *
 * Also asserts the published spec lists ONLY contract-defined paths.
 */
@SpringBootTest(
    classes = {TestGatewayApplication.class, GatewayIntegrationTest.StubDelegateConfiguration.class},
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
        "app.transfer.api.enabled=true",
        "springdoc.paths-to-match=/api/**",
        "springdoc.swagger-ui.enabled=false"
    })
class OpenApiBaselineTest {

    private static final ObjectMapper SORTED_MAPPER = new ObjectMapper()
        .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
    private static final Path BASELINE =
        Path.of("src/test/resources/openapi-baseline.json");

    @Value("${local.server.port}")
    int port;

    @Test
    void publishedSpecMatchesBaselineAndOnlyContractsAreDocumented() throws Exception {
        RestClient rest = RestClient.builder()
            .baseUrl("http://localhost:" + port)
            .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {
            })
            .build();

        ResponseEntity<String> docs = rest.get().uri("/v3/api-docs").retrieve().toEntity(String.class);
        assertThat(docs.getStatusCode()).isEqualTo(HttpStatus.OK);

        JsonNode actual = normalize(SORTED_MAPPER.readTree(docs.getBody()));

        // Negative contract check: only /api/* paths, and only the contract-defined ones.
        assertThat(actual.at("/paths").fieldNames())
            .toIterable()
            .containsExactlyInAnyOrder(
                "/api/orders", "/api/chain/status", "/api/transfers",
                "/api/transfers/{instructionId}", "/api/auth/getAccessToken");

        if (Boolean.parseBoolean(System.getProperty("openapi.baseline.update", "false"))) {
            Files.createDirectories(BASELINE.getParent());
            Files.writeString(BASELINE, SORTED_MAPPER.writerWithDefaultPrettyPrinter()
                .writeValueAsString(actual) + '\n');
            return;
        }

        assertThat(BASELINE.toFile())
            .as("openapi baseline is missing - regenerate with -Dopenapi.baseline.update=true")
            .exists();
        JsonNode expected = normalize(SORTED_MAPPER.readTree(Files.readString(BASELINE)));
        assertThat(SORTED_MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(actual))
            .as("generated OpenAPI spec differs from the committed baseline; "
                + "regenerate with -Dopenapi.baseline.update=true after an intentional contract change")
            .isEqualTo(SORTED_MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(expected));
    }

    @Test
    void servesCustomSwaggerUiPageAtSwaggerUiIndex() {
        RestClient rest = RestClient.builder()
            .baseUrl("http://localhost:" + port)
            .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {
            })
            .build();

        ResponseEntity<String> page = rest.get().uri("/swagger-ui/index.html")
            .retrieve().toEntity(String.class);
        assertThat(page.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(page.getHeaders().getContentType().toString()).startsWith("text/html");
        assertThat(page.getBody())
            .contains("id=\"swagger-ui\"")
            .contains("/v3/api-docs");

        ResponseEntity<String> redirect = rest.get().uri("/swagger-ui.html")
            .retrieve().toEntity(String.class);
        assertThat(redirect.getStatusCode()).isEqualTo(HttpStatus.FOUND);
        assertThat(redirect.getHeaders().getLocation().toString())
            .endsWith("/swagger-ui/index.html");
    }

    /** Normalizes anything environment-dependent out of the generated spec. */
    private static JsonNode normalize(JsonNode node) throws Exception {
        // sorted serialization of maps is enabled on SORTED_MAPPER; no further
        // cleanup needed — paths/schemas are fully deterministic.
        return node;
    }
}
