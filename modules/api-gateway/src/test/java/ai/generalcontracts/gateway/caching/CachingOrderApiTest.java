package ai.generalcontracts.gateway.caching;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ai.generalcontracts.contracts.OrderApi;
import ai.generalcontracts.contracts.dto.Orders;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class CachingOrderApiTest {

    private OrderApi delegate;
    private CachingOrderApi cachingApi;

    @BeforeEach
    void setUp() {
        delegate = mock(OrderApi.class);
        cachingApi = new CachingOrderApi(delegate,
            new CaffeineCache(CachingOrderApi.CACHE_NAME, Caffeine.newBuilder().build()));
    }

    @AfterEach
    void clearRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void secondGetAllIsServedFromCache() {
        List<Orders> orders = List.of(order("o-1"));
        when(delegate.getAll()).thenReturn(orders);

        assertThat(cachingApi.getAll()).isEqualTo(orders);
        assertThat(cachingApi.getAll()).isEqualTo(orders);

        verify(delegate, times(1)).getAll();
    }

    @Test
    void createEvictsCachedList() {
        when(delegate.getAll()).thenReturn(List.of(order("o-1")), List.of(order("o-1"), order("o-2")));
        when(delegate.create(order("o-2"))).thenReturn(order("o-2"));

        cachingApi.getAll();
        cachingApi.create(order("o-2"));
        assertThat(cachingApi.getAll()).hasSize(2);

        verify(delegate, times(2)).getAll();
    }

    @Test
    void cacheControlNoCacheBypassesCache() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Cache-Control", "no-cache");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        when(delegate.getAll()).thenReturn(List.of(order("o-1")));

        cachingApi.getAll();
        cachingApi.getAll();

        verify(delegate, times(2)).getAll();
    }

    private static Orders order(String id) {
        return new Orders(id, "customer", 10.0, "OPEN");
    }
}
