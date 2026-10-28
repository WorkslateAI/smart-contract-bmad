package ai.generalcontracts.gateway.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import java.util.List;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.cache.support.SimpleCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * One Caffeine cache per configured resource so each resource keeps its own
 * TTL and maximum size (gateway.cache.resources.<name>.ttl / max-size).
 */
@Configuration
public class CacheConfiguration {

    @Bean
    CacheManager gatewayCacheManager(GatewayProperties properties) {
        SimpleCacheManager cacheManager = new SimpleCacheManager();
        List<CaffeineCache> caches = properties.cache().resources().entrySet().stream()
            .map(entry -> new CaffeineCache(entry.getKey(),
                Caffeine.newBuilder()
                    .expireAfterWrite(entry.getValue().ttl())
                    .maximumSize(entry.getValue().maxSize())
                    .build()))
            .toList();
        cacheManager.setCaches(caches);
        return cacheManager;
    }
}
