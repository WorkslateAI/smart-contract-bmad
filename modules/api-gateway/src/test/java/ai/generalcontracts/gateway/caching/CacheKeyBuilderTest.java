package ai.generalcontracts.gateway.caching;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class CacheKeyBuilderTest {

    @AfterEach
    void clearRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void buildJoinsResourceAndParts() {
        assertThat(CacheKeyBuilder.build("orders", "all")).isEqualTo("orders|all");
        assertThat(CacheKeyBuilder.build("transfers", "abc", 7)).isEqualTo("transfers|abc|7");
        assertThat(CacheKeyBuilder.build("chain-status", "status"))
            .isNotEqualTo(CacheKeyBuilder.build("chain-status", "other"));
    }

    @Test
    void scopedKeyIsAnonymousWithoutRequestContext() {
        assertThat(CacheKeyBuilder.buildScoped("transfers", "id-1"))
            .endsWith("|auth:anonymous");
    }

    @Test
    void scopedKeyVariesWithAuthorizationHeader() {
        MockHttpServletRequest first = new MockHttpServletRequest();
        first.addHeader(HttpHeaders.AUTHORIZATION, "Bearer token-a");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(first));
        String keyA = CacheKeyBuilder.buildScoped("transfers", "id-1");

        MockHttpServletRequest second = new MockHttpServletRequest();
        second.addHeader(HttpHeaders.AUTHORIZATION, "Bearer token-b");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(second));
        String keyB = CacheKeyBuilder.buildScoped("transfers", "id-1");

        assertThat(keyA).isNotEqualTo(keyB);
        assertThat(keyA).startsWith("transfers|id-1|auth:");
        assertThat(keyA).doesNotContain("token-a");
    }

    @Test
    void scopedKeyIsStableForSameToken() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer token-a");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        assertThat(CacheKeyBuilder.buildScoped("transfers", "id-1"))
            .isEqualTo(CacheKeyBuilder.buildScoped("transfers", "id-1"));
    }
}
