package ai.generalcontracts.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

/**
 * Proves the /api/auth/** rate-limit route override binds: with a capacity of
 * 1 request per hour, the second token request is rejected with 429 and the
 * standard rate-limit headers. Isolated in its own context so the shared
 * unauthenticated (IP-keyed) bucket cannot starve other tests.
 */
@SpringBootTest(
    classes = {TestGatewayApplication.class, GatewayIntegrationTest.StubDelegateConfiguration.class},
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
        "gateway.ratelimit.enabled=true",
        "gateway.ratelimit.routes[/api/auth/**].capacity=1",
        "gateway.ratelimit.routes[/api/auth/**].refill-tokens=1",
        "gateway.ratelimit.routes[/api/auth/**].refill-period=1h"
    })
class AccessTokenRateLimitTest {

    @Value("${local.server.port}")
    int port;

    private ResponseEntity<String> requestToken() {
        return RestClient.builder()
            .baseUrl("http://localhost:" + port)
            .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {
            })
            .build()
            .post().uri("/api/auth/getAccessToken")
            .contentType(MediaType.APPLICATION_JSON)
            .body(Map.of("clientId", "application-client", "grantType", "client_credentials"))
            .retrieve().toEntity(String.class);
    }

    @Test
    void authRouteIsCappedByItsDedicatedLimit() {
        assertThat(requestToken().getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<String> rejected = requestToken();

        assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(rejected.getHeaders().getFirst("X-RateLimit-Limit")).isEqualTo("1");
        assertThat(rejected.getHeaders().getFirst("Retry-After")).isNotNull();
    }
}
