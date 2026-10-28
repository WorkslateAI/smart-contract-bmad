package ai.generalcontracts.gateway.filter;

import static org.assertj.core.api.Assertions.assertThat;

import ai.generalcontracts.gateway.config.GatewayProperties;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RateLimitFilterTest {

    private RateLimitFilter filter;

    @BeforeEach
    void setUp() {
        GatewayProperties properties = new GatewayProperties(
            null, null,
            new GatewayProperties.RateLimit(
                true, GatewayProperties.KeyStrategy.JWT_SUBJECT,
                2, 2, Duration.ofHours(1), Map.of()));
        filter = new RateLimitFilter(properties);
    }

    @Test
    void allowsRequestsWithinCapacity() throws Exception {
        for (int i = 0; i < 2; i++) {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/orders");
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();

            filter.doFilter(request, response, chain);

            assertThat(response.getStatus()).isEqualTo(HttpStatus.OK.value());
            assertThat(chain.getRequest()).isNotNull();
            assertThat(response.getHeader(RateLimitFilter.LIMIT_HEADER)).isEqualTo("2");
            assertThat(response.getHeader(RateLimitFilter.REMAINING_HEADER))
                .isEqualTo(String.valueOf(1 - i));
        }
    }

    @Test
    void rejectsWhenBucketIsExhausted() throws Exception {
        for (int i = 0; i < 2; i++) {
            filter.doFilter(new MockHttpServletRequest("GET", "/api/orders"),
                new MockHttpServletResponse(), new MockFilterChain());
        }

        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(new MockHttpServletRequest("GET", "/api/orders"), response, chain);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS.value());
        assertThat(chain.getRequest()).isNull();
        assertThat(response.getHeader("Retry-After")).isNotNull();
        assertThat(response.getHeader(RateLimitFilter.LIMIT_HEADER)).isEqualTo("2");
        assertThat(response.getHeader(RateLimitFilter.REMAINING_HEADER)).isEqualTo("0");
        assertThat(response.getContentType()).contains("application/problem+json");
    }

    @Test
    void keysBucketsPerClientIp() throws Exception {
        MockHttpServletRequest firstClient = new MockHttpServletRequest("GET", "/api/orders");
        firstClient.setRemoteAddr("10.0.0.1");
        MockHttpServletRequest secondClient = new MockHttpServletRequest("GET", "/api/orders");
        secondClient.setRemoteAddr("10.0.0.2");

        for (int i = 0; i < 2; i++) {
            filter.doFilter(firstClient, new MockHttpServletResponse(), new MockFilterChain());
        }

        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(secondClient, response, chain);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK.value());
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void keysBucketsPerJwtSubjectWhenStrategyIsSubject() throws Exception {
        String tokenA = "Bearer " + jwt("alice");
        String tokenB = "Bearer " + jwt("bob");

        for (int i = 0; i < 2; i++) {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/orders");
            request.addHeader("Authorization", tokenA);
            filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
        }

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/orders");
        request.addHeader("Authorization", tokenB);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK.value());
        assertThat(chain.getRequest()).isNotNull();
    }

    private static String jwt(String subject) {
        String header = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString("{\"alg\":\"none\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String payload = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString(("{\"sub\":\"" + subject + "\"}")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return header + '.' + payload + ".sig";
    }
}
