package ai.generalcontracts.gateway.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Correlation handling for every request entering the application. Reads or
 * generates X-Request-Id / X-Correlation-Id (falling back to a UUID when the
 * header is absent or fails validation), stores them in the MDC for log lines
 * and downstream propagation, and echoes them on the response. An optional
 * X-Transaction-Id is forwarded the same way. In-process delegates read the
 * MDC values on the same thread.
 *
 * Consolidates the legacy startup observability filter — this is now the only
 * correlation filter.
 */
public class CorrelationIdFilter extends OncePerRequestFilter {

    public static final String HEADER_NAME = "X-Correlation-Id";
    public static final String REQUEST_ID_HEADER = "X-Request-Id";
    public static final String TRANSACTION_ID_HEADER = "X-Transaction-Id";

    public static final String MDC_KEY = "correlationId";
    public static final String REQUEST_ID_MDC_KEY = "requestId";
    public static final String TRANSACTION_ID_MDC_KEY = "transactionId";

    private static final Pattern SAFE_IDENTIFIER = Pattern.compile("[A-Za-z0-9._:-]{1,128}");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String requestId = safeIdentifier(request.getHeader(REQUEST_ID_HEADER));
        if (requestId == null) {
            requestId = UUID.randomUUID().toString();
        }
        String correlationId = safeIdentifier(request.getHeader(HEADER_NAME));
        if (correlationId == null) {
            correlationId = requestId;
        }
        String transactionId = safeIdentifier(request.getHeader(TRANSACTION_ID_HEADER));

        MDC.put(REQUEST_ID_MDC_KEY, requestId);
        MDC.put(MDC_KEY, correlationId);
        MDC.remove(TRANSACTION_ID_MDC_KEY);
        if (transactionId != null) {
            MDC.put(TRANSACTION_ID_MDC_KEY, transactionId);
        }
        response.setHeader(REQUEST_ID_HEADER, requestId);
        response.setHeader(HEADER_NAME, correlationId);
        if (transactionId != null) {
            response.setHeader(TRANSACTION_ID_HEADER, transactionId);
        }
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(REQUEST_ID_MDC_KEY);
            MDC.remove(MDC_KEY);
            MDC.remove(TRANSACTION_ID_MDC_KEY);
        }
    }

    private static String safeIdentifier(String value) {
        return value != null && SAFE_IDENTIFIER.matcher(value).matches() ? value : null;
    }
}
