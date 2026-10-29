package ai.generalcontracts.gateway.config;

import ai.generalcontracts.gateway.filter.CorrelationIdFilter;
import ai.generalcontracts.gateway.filter.RateLimitFilter;
import ai.generalcontracts.gateway.filter.RequestLoggingFilter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/**
 * Servlet filter order: correlation ID -> logging -> rate limiting.
 * Caching is intentionally not a servlet filter: it sits at the decorator
 * layer in front of the local contract delegates (see GatewayApiConfiguration).
 *
 * Correlation and request logging apply to every request (the gateway owns
 * them app-wide now that the legacy observability filter is gone). Rate
 * limiting applies only to the contract API surface /api/* — actuator,
 * swagger, and other internal paths are never rate-limited.
 */
@Configuration
public class FilterConfiguration {

    @Bean
    @ConditionalOnProperty(name = "gateway.logging.enabled", havingValue = "true", matchIfMissing = true)
    FilterRegistrationBean<CorrelationIdFilter> correlationIdFilter() {
        FilterRegistrationBean<CorrelationIdFilter> registration =
            new FilterRegistrationBean<>(new CorrelationIdFilter());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    @Bean
    @ConditionalOnProperty(name = "gateway.logging.enabled", havingValue = "true", matchIfMissing = true)
    FilterRegistrationBean<RequestLoggingFilter> requestLoggingFilter() {
        FilterRegistrationBean<RequestLoggingFilter> registration =
            new FilterRegistrationBean<>(new RequestLoggingFilter());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
        return registration;
    }

    @Bean
    @ConditionalOnProperty(name = "gateway.ratelimit.enabled", havingValue = "true")
    FilterRegistrationBean<RateLimitFilter> rateLimitFilter(GatewayProperties properties) {
        FilterRegistrationBean<RateLimitFilter> registration =
            new FilterRegistrationBean<>(new RateLimitFilter(properties));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 2);
        registration.addUrlPatterns("/api/*");
        return registration;
    }
}
