package ai.generalcontracts.startup.config.filters;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import ai.generalcontracts.startup.observability.SecurityAuditLogger;
import jakarta.servlet.FilterChain;
import java.security.cert.X509Certificate;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Unit coverage for the mTLS gate that the HTTP-profile MockMvc tests cannot
 * exercise: {@code server.ssl.enabled=false} there, so the filter is inert.
 * These cases pin the {@code sslEnabled=true} contract — an authenticated
 * request on a gated route is denied without a TLS-presented certificate,
 * forwarded headers never count, and unlisted routes are never filtered.
 */
class ClientCertificateFilterTest {

    private static final String CERTIFICATE_ATTRIBUTE = "jakarta.servlet.request.X509Certificate";

    private final SecurityAuditLogger auditLogger = mock(SecurityAuditLogger.class);
    private final FilterChain chain = mock(FilterChain.class);

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void authenticatedCallerWithoutCertificateIsDeniedWhenSslIsOn() throws Exception {
        ClientCertificateFilter filter = new ClientCertificateFilter(auditLogger, true);
        authenticated();
        MockHttpServletRequest request = request("GET", "/api/orders");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentType()).isEqualTo("application/json");
        assertThat(response.getContentAsString()).isEqualTo("{\"error\":\"forbidden\"}");
        verify(auditLogger).clientCertificateDenied(request);
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void authenticatedCallerWithCertificateProceedsWhenSslIsOn() throws Exception {
        ClientCertificateFilter filter = new ClientCertificateFilter(auditLogger, true);
        authenticated();
        MockHttpServletRequest request = request("GET", "/api/orders");
        request.setAttribute(CERTIFICATE_ATTRIBUTE,
            new X509Certificate[] {mock(X509Certificate.class)});
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
    }

    @Test
    void certificateHeadersAndEmptyChainsNeverCountAsTransportIdentity() throws Exception {
        ClientCertificateFilter filter = new ClientCertificateFilter(auditLogger, true);
        authenticated();
        MockHttpServletRequest request = request("GET", "/api/orders");
        request.addHeader("X-Forwarded-Client-Cert", "forged-certificate");
        request.setAttribute(CERTIFICATE_ATTRIBUTE, new X509Certificate[] {null});
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(403);
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void gateIsInertWhenSslIsOff() throws Exception {
        ClientCertificateFilter filter = new ClientCertificateFilter(auditLogger, false);
        authenticated();
        MockHttpServletRequest request = request("GET", "/api/orders");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
        verify(auditLogger, never()).clientCertificateDenied(any());
    }

    @Test
    void unauthenticatedAndAnonymousCallersAreLeftToTheBearerLayer() throws Exception {
        ClientCertificateFilter filter = new ClientCertificateFilter(auditLogger, true);

        MockHttpServletRequest anonymous = request("GET", "/api/orders");
        filter.doFilter(anonymous, new MockHttpServletResponse(), chain);
        verify(chain).doFilter(any(), any());

        SecurityContextHolder.getContext().setAuthentication(
            new AnonymousAuthenticationToken("key", "anonymous",
                AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
        MockHttpServletRequest anonymousToken = request("GET", "/api/orders");
        filter.doFilter(anonymousToken, new MockHttpServletResponse(), chain);
        verify(chain, org.mockito.Mockito.times(2)).doFilter(any(), any());
    }

    @Test
    void healthAndUnlistedRoutesAreNeverFiltered() throws Exception {
        ClientCertificateFilter filter = new ClientCertificateFilter(auditLogger, true);
        authenticated();
        for (String path : new String[] {
            "/actuator/health", "/v3/api-docs", "/swagger-ui/index.html",
            "/api/auth/getAccessToken", "/unlisted"}) {
            MockHttpServletRequest request = request("GET", path);
            filter.doFilter(request, new MockHttpServletResponse(), chain);
        }
        verify(chain, org.mockito.Mockito.times(5)).doFilter(any(), any());
        verify(auditLogger, never()).clientCertificateDenied(any());
    }

    @Test
    void gatedPrefixesCoverTransfersUsersAdminAndActuator() throws Exception {
        ClientCertificateFilter filter = new ClientCertificateFilter(auditLogger, true);
        authenticated();
        for (String path : new String[] {
            "/api/transfers/t-1", "/api/user/profile", "/api/admin/status",
            "/api/chain/status", "/actuator/metrics"}) {
            MockHttpServletRequest request = request("GET", path);
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(request, response, chain);
            assertThat(response.getStatus()).isEqualTo(403);
        }
        verify(chain, never()).doFilter(any(), any());
    }

    private static MockHttpServletRequest request(String method, String uri) {
        return new MockHttpServletRequest(method, uri);
    }

    private static void authenticated() {
        SecurityContextHolder.getContext().setAuthentication(
            new TestingAuthenticationToken("user-a", "n/a", List.of()));
    }
}
