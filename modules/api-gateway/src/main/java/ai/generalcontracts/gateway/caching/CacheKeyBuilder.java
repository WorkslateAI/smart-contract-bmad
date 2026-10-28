package ai.generalcontracts.gateway.caching;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Builds cache keys from the resource name plus discriminating parts
 * (path variables, query-relevant params). Scoped keys additionally fold in a
 * hash of the Authorization header so per-principal responses (e.g. transfer
 * lookups, which are tenant/principal-scoped downstream) never leak across
 * callers.
 */
public final class CacheKeyBuilder {

    private static final String ANONYMOUS = "anonymous";

    private CacheKeyBuilder() {
    }

    /** Key for shared resources where the response is identical for all callers. */
    public static String build(String resource, Object... parts) {
        return join(resource, parts);
    }

    /** Key for principal-scoped resources; appends a hash of the bearer token. */
    public static String buildScoped(String resource, Object... parts) {
        return join(resource, parts) + "|auth:" + authHash();
    }

    private static String join(String resource, Object... parts) {
        StringBuilder key = new StringBuilder(resource);
        for (Object part : parts) {
            key.append('|').append(part == null ? "" : part);
        }
        return key.toString();
    }

    private static String authHash() {
        ServletRequestAttributes attributes =
            (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return ANONYMOUS;
        }
        HttpServletRequest request = attributes.getRequest();
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (!StringUtils.hasText(authorization)) {
            return ANONYMOUS;
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(authorization.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashed, 0, 8);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required by the platform", exception);
        }
    }
}
