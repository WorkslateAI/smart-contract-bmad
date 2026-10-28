package ai.generalcontracts.startup;

import static org.assertj.core.api.Assertions.assertThat;

import ai.generalcontracts.startup.util.RequestPathResolver;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class RequestPathResolverTest {
    @Test
    void prefersServletPathWhenAvailable() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setServletPath("/api/orders");
        request.setRequestURI("/context/api/orders");
        request.setContextPath("/context");

        assertThat(RequestPathResolver.resolve(request)).isEqualTo("/api/orders");
    }

    @Test
    void removesContextPathWhenServletPathIsUnavailable() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/context/api/orders");
        request.setContextPath("/context");

        assertThat(RequestPathResolver.resolve(request)).isEqualTo("/api/orders");
    }
}
