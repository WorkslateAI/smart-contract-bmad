package ai.generalcontracts.gateway.filter;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * Unit coverage for CorrelationIdFilter — ported from the removed
 * startup RequestCorrelationFilter test, plus the generate-when-absent path.
 */
class CorrelationIdFilterTest {
    private final CorrelationIdFilter filter = new CorrelationIdFilter();

    @Test
    void propagatesSafeIdentifiersAndClearsThreadContext() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Request-Id", "request-42");
        request.addHeader("X-Correlation-Id", "correlation-42");
        request.addHeader("X-Transaction-Id", "tx-42");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {
            assertThat(MDC.get("requestId")).isEqualTo("request-42");
            assertThat(MDC.get("correlationId")).isEqualTo("correlation-42");
            assertThat(MDC.get("transactionId")).isEqualTo("tx-42");
        });

        assertThat(response.getHeader("X-Request-Id")).isEqualTo("request-42");
        assertThat(response.getHeader("X-Correlation-Id")).isEqualTo("correlation-42");
        assertThat(response.getHeader("X-Transaction-Id")).isEqualTo("tx-42");
        assertThat(MDC.get("requestId")).isNull();
        assertThat(MDC.get("correlationId")).isNull();
        assertThat(MDC.get("transactionId")).isNull();
    }

    @Test
    void replacesUntrustedIdentifiers() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Correlation-Id", "bad\r\nforged=true");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {
        });

        assertThat(response.getHeader("X-Correlation-Id")).matches("[0-9a-f-]{36}");
        assertThat(response.getHeader("X-Request-Id")).matches("[0-9a-f-]{36}");
        assertThat(response.getHeader("X-Transaction-Id")).isNull();
    }

    @Test
    void correlationIdFallsBackToRequestId() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Request-Id", "request-7");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {
            assertThat(MDC.get("correlationId")).isEqualTo("request-7");
        });

        assertThat(response.getHeader("X-Correlation-Id")).isEqualTo("request-7");
    }
}
