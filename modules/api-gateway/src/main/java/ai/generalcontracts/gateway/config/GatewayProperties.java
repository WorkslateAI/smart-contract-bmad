package ai.generalcontracts.gateway.config;

import java.time.Duration;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Gateway configuration. All cross-cutting concerns are independently toggleable:
 * gateway.logging.enabled, gateway.cache.enabled, gateway.ratelimit.enabled.
 */
@ConfigurationProperties(prefix = "gateway")
public record GatewayProperties(
    Logging logging,
    CacheSettings cache,
    RateLimit ratelimit
) {

    public GatewayProperties {
        if (logging == null) {
            logging = new Logging(true);
        }
        if (cache == null) {
            cache = new CacheSettings(false, null);
        }
        if (ratelimit == null) {
            ratelimit = new RateLimit(false, null, 0, 0, null, null);
        }
    }

    public record Logging(boolean enabled) {
    }

    public record CacheSettings(boolean enabled, Map<String, CacheResource> resources) {
        public CacheSettings {
            if (resources == null) {
                resources = Map.of();
            }
        }
    }

    /** Per-resource TTL and maximum cache size. */
    public record CacheResource(Duration ttl, long maxSize) {
        public CacheResource {
            if (ttl == null) {
                ttl = Duration.ofSeconds(30);
            }
        }
    }

    public record RateLimit(
        boolean enabled,
        KeyStrategy keyStrategy,
        long capacity,
        long refillTokens,
        Duration refillPeriod,
        Map<String, RouteLimit> routes
    ) {
        public RateLimit {
            if (keyStrategy == null) {
                keyStrategy = KeyStrategy.JWT_SUBJECT;
            }
            if (capacity <= 0) {
                capacity = 100;
            }
            if (refillTokens <= 0) {
                refillTokens = capacity;
            }
            if (refillPeriod == null) {
                refillPeriod = Duration.ofMinutes(1);
            }
            if (routes == null) {
                routes = Map.of();
            }
        }
    }

    /** Per-route override; map keys are Ant-style path patterns. */
    public record RouteLimit(long capacity, long refillTokens, Duration refillPeriod) {
        public RouteLimit {
            if (capacity <= 0) {
                capacity = 100;
            }
            if (refillTokens <= 0) {
                refillTokens = capacity;
            }
            if (refillPeriod == null) {
                refillPeriod = Duration.ofMinutes(1);
            }
        }
    }

    public enum KeyStrategy {
        JWT_SUBJECT,
        CLIENT_IP
    }
}
