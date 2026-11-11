package ai.generalcontracts.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import ai.generalcontracts.contracts.AccessTokenApi;
import ai.generalcontracts.contracts.ChainStatusApi;
import ai.generalcontracts.contracts.OrderApi;
import ai.generalcontracts.contracts.TransferApi;
import ai.generalcontracts.contracts.dto.AccessTokenRequest;
import ai.generalcontracts.contracts.dto.AccessTokenResponse;
import ai.generalcontracts.contracts.dto.ChainStatus;
import ai.generalcontracts.contracts.dto.Orders;
import ai.generalcontracts.contracts.dto.TransferRequest;
import ai.generalcontracts.contracts.dto.TransferResponse;
import ai.generalcontracts.contracts.dto.TransferStatus;
import ai.generalcontracts.gateway.filter.CorrelationIdFilter;
import java.math.BigInteger;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

/**
 * End-to-end checks against stubbed local delegates: cache hits avoid the
 * delegate call, 429 path, correlation ID propagation into the delegate
 * (via MDC), error pass-through, and the Authorization header parameter.
 * The local*Api beans stand in for the real adapters that live in
 * modules/contracts (ai.generalcontracts.startup.gateway).
 */
@SpringBootTest(
    classes = {TestGatewayApplication.class, GatewayIntegrationTest.StubDelegateConfiguration.class},
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
        "app.transfer.api.enabled=true",
        "gateway.cache.enabled=true",
        "gateway.cache.resources.orders.ttl=60s",
        "gateway.cache.resources.orders.max-size=100",
        "gateway.cache.resources.transfers.ttl=60s",
        "gateway.cache.resources.transfers.max-size=100",
        "gateway.cache.resources.chain-status.ttl=60s",
        "gateway.cache.resources.chain-status.max-size=10",
        "gateway.ratelimit.enabled=true",
        "gateway.ratelimit.capacity=1000",
        "gateway.ratelimit.refill-tokens=1000",
        "gateway.ratelimit.refill-period=1h",
        "gateway.ratelimit.routes[/api/chain/**].capacity=2",
        "gateway.ratelimit.routes[/api/chain/**].refill-tokens=2",
        "gateway.ratelimit.routes[/api/chain/**].refill-period=1h"
    })
class GatewayIntegrationTest {

    @Value("${local.server.port}")
    int port;

    @Autowired
    StubOrderApi stubOrders;

    @Autowired
    StubTransferApi stubTransfers;

    @Autowired
    StubChainStatusApi stubChainStatus;

    @Autowired
    StubAccessTokenApi stubAccessToken;

    @Autowired
    CacheManager cacheManager;

    private RestClient rest;

    @BeforeEach
    void setUp() {
        stubOrders.reset();
        stubTransfers.reset();
        stubChainStatus.reset();
        for (String name : List.of("orders", "transfers", "chain-status")) {
            var cache = cacheManager.getCache(name);
            if (cache != null) {
                cache.clear();
            }
        }
        rest = RestClient.builder()
            .baseUrl("http://localhost:" + port)
            .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {
            })
            .build();
    }

    private ResponseEntity<String> get(String path) {
        return get(path, new HttpHeaders());
    }

    private ResponseEntity<String> get(String path, HttpHeaders headers) {
        return rest.get().uri(path)
            .headers(http -> http.addAll(headers))
            .retrieve().toEntity(String.class);
    }

    private ResponseEntity<String> post(String path, Object body) {
        return rest.post().uri(path)
            .contentType(MediaType.APPLICATION_JSON)
            .body(body)
            .retrieve().toEntity(String.class);
    }

    @Test
    void cacheHitAvoidsSecondDelegateCall() {
        ResponseEntity<String> first = get("/api/orders");
        ResponseEntity<String> second = get("/api/orders");

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(first.getBody()).isEqualTo(second.getBody());
        assertThat(stubOrders.calls.get()).isEqualTo(1);
    }

    @Test
    void createEvictsCachedList() {
        get("/api/orders");
        post("/api/orders", Map.of("customer", "acme", "amount", 5.0, "status", "OPEN"));
        get("/api/orders");

        // 1st GET + POST + 2nd GET (cache was evicted) = 3 delegate calls
        assertThat(stubOrders.calls.get()).isEqualTo(3);
    }

    @Test
    void rateLimitedRequestsGet429WithRetryAfter() {
        // /api/chain/** is capped at 2 per hour in test properties.
        HttpHeaders bypass = new HttpHeaders();
        bypass.add(HttpHeaders.CACHE_CONTROL, "no-cache");

        get("/api/chain/status", bypass);
        get("/api/chain/status", bypass);

        ResponseEntity<String> rejected = get("/api/chain/status", bypass);

        assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(rejected.getHeaders().getFirst("Retry-After")).isNotNull();
        assertThat(rejected.getHeaders().getFirst("X-RateLimit-Limit")).isEqualTo("2");
        assertThat(rejected.getHeaders().getFirst("X-RateLimit-Remaining")).isEqualTo("0");
    }

    @Test
    void correlationIdIsPropagatedToDelegate() {
        String correlationId = "corr-test-123";
        HttpHeaders headers = new HttpHeaders();
        headers.add(CorrelationIdFilter.HEADER_NAME, correlationId);

        ResponseEntity<String> response = get("/api/orders", headers);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getFirst(CorrelationIdFilter.HEADER_NAME)).isEqualTo(correlationId);
        // The filter puts the ID in the MDC for the duration of the request,
        // which is how it reaches the in-process delegate.
        assertThat(stubOrders.correlationId.get()).isEqualTo(correlationId);
    }

    @Test
    void correlationIdIsGeneratedWhenAbsent() {
        ResponseEntity<String> response = get("/api/orders");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getFirst(CorrelationIdFilter.HEADER_NAME)).isNotBlank();
    }

    @Test
    void notFoundIsPreservedAsProblemDetail() {
        stubTransfers.failWithNotFound.set(true);

        ResponseEntity<String> response = get("/api/transfers/missing-id");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getHeaders().getContentType().toString())
            .contains(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        assertThat(response.getBody()).contains("Transfer instruction not found");
    }

    @Test
    void authorizationHeaderIsPassedToDelegate() {
        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.AUTHORIZATION, "Bearer test-token");

        ResponseEntity<String> response = get("/api/transfers/i-1", headers);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(stubTransfers.authorization.get()).isEqualTo("Bearer test-token");
    }

    @Test
    void invalidOrderPayloadIsRejected() {
        ResponseEntity<String> response = post("/api/orders",
            Map.of("customer", "", "amount", -1.0, "status", ""));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void accessTokenEndpointDelegatesAndRespectsClientIdValidation() {
        ResponseEntity<String> response = post("/api/auth/getAccessToken",
            Map.of("clientId", "application-client", "grantType", "client_credentials"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("access_token");
        assertThat(stubAccessToken.authorization.get()).isNull();

        ResponseEntity<String> invalid = post("/api/auth/getAccessToken",
            Map.of("clientId", "", "grantType", "client_credentials"));
        assertThat(invalid.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void routesOutsideTheContractReturn404() {
        ResponseEntity<String> response = get("/api/legacy/orders/v2");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class StubDelegateConfiguration {

        @Bean
        StubOrderApi localOrderApi() {
            return new StubOrderApi();
        }

        @Bean
        StubTransferApi localTransferApi() {
            return new StubTransferApi();
        }

        @Bean
        StubChainStatusApi localChainStatusApi() {
            return new StubChainStatusApi();
        }

        @Bean
        StubAccessTokenApi localAccessTokenApi() {
            return new StubAccessTokenApi();
        }
    }

    static class StubOrderApi implements OrderApi {
        final AtomicInteger calls = new AtomicInteger();
        final AtomicReference<String> correlationId = new AtomicReference<>();

        void reset() {
            calls.set(0);
            correlationId.set(null);
        }

        @Override
        public Orders create(Orders order) {
            calls.incrementAndGet();
            return new Orders("o-2", order.customer(), order.amount(), order.status());
        }

        @Override
        public List<Orders> getAll() {
            calls.incrementAndGet();
            correlationId.set(MDC.get(CorrelationIdFilter.MDC_KEY));
            return List.of(new Orders("o-1", "acme", 10.0, "OPEN"));
        }
    }

    static class StubTransferApi implements TransferApi {
        final AtomicReference<String> authorization = new AtomicReference<>();
        final AtomicBoolean failWithNotFound = new AtomicBoolean();

        void reset() {
            authorization.set(null);
            failWithNotFound.set(false);
        }

        @Override
        public ResponseEntity<TransferResponse> create(TransferRequest request, String authorization) {
            this.authorization.set(authorization);
            return ResponseEntity.accepted().body(response("i-new"));
        }

        @Override
        public TransferResponse get(String instructionId, String authorization) {
            this.authorization.set(authorization);
            if (failWithNotFound.get()) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Transfer instruction not found");
            }
            return response(instructionId);
        }

        private static TransferResponse response(String instructionId) {
            return new TransferResponse(
                instructionId,
                "0x0000000000000000000000000000000000000001",
                "0x0000000000000000000000000000000000000002",
                "TKN",
                "1.0",
                1L,
                TransferStatus.RECEIVED,
                null,
                null,
                Instant.EPOCH,
                Instant.EPOCH);
        }
    }

    static class StubAccessTokenApi implements AccessTokenApi {
        final AtomicReference<String> authorization = new AtomicReference<>();

        @Override
        public AccessTokenResponse getAccessToken(AccessTokenRequest request, String authorization) {
            this.authorization.set(authorization);
            return new AccessTokenResponse("stub-signed-jwt", "Bearer", 259200);
        }
    }

    static class StubChainStatusApi implements ChainStatusApi {
        final AtomicInteger calls = new AtomicInteger();

        void reset() {
            calls.set(0);
        }

        @Override
        public ChainStatus status() {
            calls.incrementAndGet();
            return new ChainStatus(BigInteger.ONE, BigInteger.valueOf(10));
        }
    }
}