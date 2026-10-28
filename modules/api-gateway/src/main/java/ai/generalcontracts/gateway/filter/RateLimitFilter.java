package ai.generalcontracts.gateway.filter;

import ai.generalcontracts.gateway.config.GatewayProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.Refill;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.util.AntPathMatcher;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Bucket4j token-bucket rate limiter. Buckets are keyed by JWT subject
 * (default) or client IP, plus the matched route so per-route overrides do not
 * share limits. Rejected requests get 429 with Retry-After and X-RateLimit-*
 * headers on every response.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    static final String LIMIT_HEADER = "X-RateLimit-Limit";
    static final String REMAINING_HEADER = "X-RateLimit-Remaining";

    private final GatewayProperties.RateLimit settings;
    private final ConcurrentMap<String, Bucket> buckets = new ConcurrentHashMap<>();
    private final AntPathMatcher pathMatcher = new AntPathMatcher();
    private final ObjectMapper objectMapper = new ObjectMapper();

    public RateLimitFilter(GatewayProperties properties) {
        this.settings = properties.ratelimit();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        Map.Entry<String, GatewayProperties.RouteLimit> route = resolveRoute(request.getRequestURI());
        String routeKey = route != null ? route.getKey() : "default";
        long capacity = route != null ? route.getValue().capacity() : settings.capacity();
        long refillTokens = route != null ? route.getValue().refillTokens() : settings.refillTokens();
        Duration refillPeriod = route != null ? route.getValue().refillPeriod() : settings.refillPeriod();

        String bucketKey = resolveClientKey(request) + '|' + routeKey;
        Bucket bucket = buckets.computeIfAbsent(bucketKey, key -> newBucket(capacity, refillTokens, refillPeriod));

        ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
        response.setHeader(LIMIT_HEADER, String.valueOf(capacity));
        response.setHeader(REMAINING_HEADER, String.valueOf(Math.max(probe.getRemainingTokens(), 0)));
        if (!probe.isConsumed()) {
            long retryAfterSeconds = Math.max(1L, (long) Math.ceil(probe.getNanosToWaitForRefill() / 1_000_000_000.0));
            response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfterSeconds));
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.TOO_MANY_REQUESTS);
            problem.setTitle("Rate limit exceeded");
            problem.setDetail("Too many requests for " + request.getMethod() + ' ' + request.getRequestURI());
            problem.setProperty("retryAfterSeconds", retryAfterSeconds);
            objectMapper.writeValue(response.getWriter(), problem);
            return;
        }
        filterChain.doFilter(request, response);
    }

    private Map.Entry<String, GatewayProperties.RouteLimit> resolveRoute(String path) {
        return settings.routes().entrySet().stream()
            .filter(entry -> pathMatcher.match(entry.getKey(), path))
            .findFirst()
            .orElse(null);
    }

    private String resolveClientKey(HttpServletRequest request) {
        if (settings.keyStrategy() == GatewayProperties.KeyStrategy.JWT_SUBJECT) {
            String subject = jwtSubject(request.getHeader(HttpHeaders.AUTHORIZATION));
            if (subject != null) {
                return "sub:" + subject;
            }
        }
        String forwardedFor = request.getHeader("X-Forwarded-For");
        if (StringUtils.hasText(forwardedFor)) {
            return "ip:" + forwardedFor.split(",")[0].trim();
        }
        return "ip:" + request.getRemoteAddr();
    }

    private String jwtSubject(String authorization) {
        if (!StringUtils.hasText(authorization) || !authorization.startsWith("Bearer ")) {
            return null;
        }
        String[] parts = authorization.substring("Bearer ".length()).split("\\.");
        if (parts.length < 2) {
            return null;
        }
        try {
            JsonNode payload = objectMapper.readTree(Base64.getUrlDecoder().decode(parts[1]));
            JsonNode subject = payload.get("sub");
            return subject != null && subject.isTextual() ? subject.asText() : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Bucket newBucket(long capacity, long refillTokens, Duration refillPeriod) {
        return Bucket.builder()
            .addLimit(Bandwidth.classic(capacity, Refill.intervally(refillTokens, refillPeriod)))
            .build();
    }
}
