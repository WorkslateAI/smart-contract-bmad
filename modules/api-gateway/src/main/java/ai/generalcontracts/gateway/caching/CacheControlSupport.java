package ai.generalcontracts.gateway.caching;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.cache.Cache;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Shared helpers for the caching decorators: Cache-Control: no-cache handling
 * and unwrapping the exception type Spring's Cache.get(key, callable) uses.
 */
final class CacheControlSupport {

    private CacheControlSupport() {
    }

    /**
     * True when the current request sent Cache-Control: no-cache (or no-store),
     * meaning the caller demands a fresh downstream response.
     */
    static boolean isNoCache() {
        ServletRequestAttributes attributes =
            (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return false;
        }
        HttpServletRequest request = attributes.getRequest();
        String cacheControl = request.getHeader("Cache-Control");
        return StringUtils.hasText(cacheControl)
            && (cacheControl.contains("no-cache") || cacheControl.contains("no-store"));
    }

    /**
     * Spring wraps callable failures in Cache.ValueRetrievalException; restore
     * the original exception so downstream error mapping stays accurate.
     */
    static RuntimeException propagate(Cache.ValueRetrievalException exception) {
        if (exception.getCause() instanceof RuntimeException runtime) {
            return runtime;
        }
        return exception;
    }
}
