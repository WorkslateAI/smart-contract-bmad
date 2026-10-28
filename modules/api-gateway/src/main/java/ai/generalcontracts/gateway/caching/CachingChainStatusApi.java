package ai.generalcontracts.gateway.caching;

import ai.generalcontracts.contracts.ChainStatusApi;
import ai.generalcontracts.contracts.dto.ChainStatus;
import java.util.Objects;
import org.springframework.cache.Cache;

/**
 * Cache decorator for ChainStatusApi. The chain status is a single
 * idempotent GET with a short TTL and no mutating calls on the resource.
 */
public class CachingChainStatusApi implements ChainStatusApi {

    public static final String CACHE_NAME = "chain-status";
    private static final String STATUS_KEY = "status";

    private final ChainStatusApi delegate;
    private final Cache cache;

    public CachingChainStatusApi(ChainStatusApi delegate, Cache cache) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.cache = Objects.requireNonNull(cache,
            "cache '" + CACHE_NAME + "' must be configured under gateway.cache.resources");
    }

    @Override
    public ChainStatus status() {
        if (CacheControlSupport.isNoCache()) {
            return delegate.status();
        }
        String key = CacheKeyBuilder.build(CACHE_NAME, STATUS_KEY);
        try {
            return cache.get(key, () -> delegate.status());
        } catch (Cache.ValueRetrievalException exception) {
            throw CacheControlSupport.propagate(exception);
        }
    }
}
