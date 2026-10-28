package ai.generalcontracts.gateway.caching;

import ai.generalcontracts.contracts.OrderApi;
import ai.generalcontracts.contracts.dto.Orders;
import java.util.List;
import java.util.Objects;
import org.springframework.cache.Cache;

/**
 * Cache decorator for OrderApi. Caches the idempotent GET listing; create()
 * evicts it so subsequent reads see the new order.
 */
public class CachingOrderApi implements OrderApi {

    public static final String CACHE_NAME = "orders";
    private static final String LIST_KEY = "all";

    private final OrderApi delegate;
    private final Cache cache;

    public CachingOrderApi(OrderApi delegate, Cache cache) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.cache = Objects.requireNonNull(cache,
            "cache '" + CACHE_NAME + "' must be configured under gateway.cache.resources");
    }

    @Override
    public Orders create(Orders order) {
        Orders created = delegate.create(order);
        cache.evict(CacheKeyBuilder.build(CACHE_NAME, LIST_KEY));
        return created;
    }

    @Override
    @SuppressWarnings("unchecked")
    public List<Orders> getAll() {
        if (CacheControlSupport.isNoCache()) {
            return delegate.getAll();
        }
        String key = CacheKeyBuilder.build(CACHE_NAME, LIST_KEY);
        try {
            return (List<Orders>) cache.get(key, () -> delegate.getAll());
        } catch (Cache.ValueRetrievalException exception) {
            throw CacheControlSupport.propagate(exception);
        }
    }
}
