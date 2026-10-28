package ai.generalcontracts.gateway.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Logs method, path, status, latency and correlation ID once per request.
 * Sensitive headers are masked and bodies are never logged.
 */
public class RequestLoggingFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RequestLoggingFilter.class);
    private static final String MASKED = "***";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        long startNanos = System.nanoTime();
        try {
            filterChain.doFilter(request, response);
        } finally {
            long latencyMs = (System.nanoTime() - startNanos) / 1_000_000;
            log.info("method={} path={} status={} latencyMs={} correlationId={} authorization={} cookie={}",
                request.getMethod(),
                request.getRequestURI(),
                response.getStatus(),
                latencyMs,
                MDC.get(CorrelationIdFilter.MDC_KEY),
                mask(request, HttpHeaders.AUTHORIZATION),
                mask(request, HttpHeaders.COOKIE));
        }
    }

    private static String mask(HttpServletRequest request, String header) {
        return StringUtils.hasText(request.getHeader(header)) ? MASKED : "-";
    }
}
