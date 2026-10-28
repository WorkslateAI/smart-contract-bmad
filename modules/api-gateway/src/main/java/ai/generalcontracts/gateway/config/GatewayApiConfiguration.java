package ai.generalcontracts.gateway.config;

import ai.generalcontracts.contracts.ChainStatusApi;
import ai.generalcontracts.contracts.OrderApi;
import ai.generalcontracts.contracts.TransferApi;
import ai.generalcontracts.gateway.caching.CachingChainStatusApi;
import ai.generalcontracts.gateway.caching.CachingOrderApi;
import ai.generalcontracts.gateway.caching.CachingTransferApi;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Exposes the primary contract-API beans the facades consume. The local*Api
 * delegates are provided by the application (modules/contracts), which calls
 * its own controllers in-process; this configuration wraps them in the
 * toggleable cache decorators.
 */
@Configuration
@EnableConfigurationProperties(GatewayProperties.class)
public class GatewayApiConfiguration {

    @Bean
    @Primary
    OrderApi orderApi(
        @Qualifier("localOrderApi") OrderApi delegate,
        CacheManager cacheManager,
        GatewayProperties properties
    ) {
        if (!properties.cache().enabled()) {
            return delegate;
        }
        return new CachingOrderApi(delegate, cacheManager.getCache(CachingOrderApi.CACHE_NAME));
    }

    @Bean
    @Primary
    @ConditionalOnProperty(name = "app.transfer.api.enabled", havingValue = "true")
    TransferApi transferApi(
        @Qualifier("localTransferApi") TransferApi delegate,
        CacheManager cacheManager,
        GatewayProperties properties
    ) {
        if (!properties.cache().enabled()) {
            return delegate;
        }
        return new CachingTransferApi(delegate, cacheManager.getCache(CachingTransferApi.CACHE_NAME));
    }

    @Bean
    @Primary
    ChainStatusApi chainStatusApi(
        @Qualifier("localChainStatusApi") ChainStatusApi delegate,
        CacheManager cacheManager,
        GatewayProperties properties
    ) {
        if (!properties.cache().enabled()) {
            return delegate;
        }
        return new CachingChainStatusApi(delegate, cacheManager.getCache(CachingChainStatusApi.CACHE_NAME));
    }
}
