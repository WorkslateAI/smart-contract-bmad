package ai.generalcontracts.gateway.caching;

import ai.generalcontracts.contracts.TransferApi;
import ai.generalcontracts.contracts.dto.TransferRequest;
import ai.generalcontracts.contracts.dto.TransferResponse;
import java.util.Objects;
import org.springframework.cache.Cache;
import org.springframework.http.ResponseEntity;

/**
 * Cache decorator for TransferApi. GET lookups are cached per instructionId
 * scoped to the calling principal (transfers are tenant/principal-scoped
 * downstream). create() evicts the created instruction's entry.
 */
public class CachingTransferApi implements TransferApi {

    public static final String CACHE_NAME = "transfers";

    private final TransferApi delegate;
    private final Cache cache;

    public CachingTransferApi(TransferApi delegate, Cache cache) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.cache = Objects.requireNonNull(cache,
            "cache '" + CACHE_NAME + "' must be configured under gateway.cache.resources");
    }

    @Override
    public ResponseEntity<TransferResponse> create(TransferRequest request, String authorization) {
        ResponseEntity<TransferResponse> response = delegate.create(request, authorization);
        TransferResponse body = response.getBody();
        if (body != null && body.instructionId() != null) {
            cache.evict(CacheKeyBuilder.buildScoped(CACHE_NAME, body.instructionId()));
        }
        return response;
    }

    @Override
    public TransferResponse get(String instructionId, String authorization) {
        if (CacheControlSupport.isNoCache()) {
            return delegate.get(instructionId, authorization);
        }
        String key = CacheKeyBuilder.buildScoped(CACHE_NAME, instructionId);
        try {
            return cache.get(key, () -> delegate.get(instructionId, authorization));
        } catch (Cache.ValueRetrievalException exception) {
            throw CacheControlSupport.propagate(exception);
        }
    }
}
