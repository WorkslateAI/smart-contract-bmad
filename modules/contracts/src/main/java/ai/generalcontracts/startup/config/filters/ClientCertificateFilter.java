package ai.generalcontracts.startup.config.filters;

import ai.generalcontracts.startup.util.RequestPathResolver;
import ai.generalcontracts.startup.observability.SecurityAuditLogger;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

public final class ClientCertificateFilter extends OncePerRequestFilter {
    private static final String CERTIFICATE_ATTRIBUTE = "jakarta.servlet.request.X509Certificate";
    private final SecurityAuditLogger auditLogger;
    private final boolean sslEnabled;

    public ClientCertificateFilter(SecurityAuditLogger auditLogger, boolean sslEnabled) {
        this.auditLogger = auditLogger;
        this.sslEnabled = sslEnabled;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = RequestPathResolver.resolve(request);
        if (request.getMethod().equals("GET")
            && (path.equals("/actuator/health") || path.startsWith("/actuator/health/"))) {
            return true;
        }
        return !(path.equals("/api/orders")
            || path.equals("/api/chain/status")
            || path.equals("/api/transfers")
            || path.startsWith("/api/transfers/")
            || path.equals("/api/user")
            || path.startsWith("/api/user/")
            || path.equals("/api/admin")
            || path.startsWith("/api/admin/")
            || path.equals("/actuator")
            || path.startsWith("/actuator/"));
    }

    @Override
    protected void doFilterInternal(
        HttpServletRequest request,
        HttpServletResponse response,
        FilterChain filterChain
    ) throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!sslEnabled
            || authentication == null
            || !authentication.isAuthenticated()
            || authentication instanceof AnonymousAuthenticationToken
            || hasTrustedCertificate(request)) {
            filterChain.doFilter(request, response);
            return;
        }

        auditLogger.clientCertificateDenied(request);
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType("application/json");
        response.getWriter().write("{\"error\":\"forbidden\"}");
    }

    private boolean hasTrustedCertificate(HttpServletRequest request) {
        Object attribute = request.getAttribute(CERTIFICATE_ATTRIBUTE);
        if (!(attribute instanceof X509Certificate[] certificates)) {
            return false;
        }
        return Arrays.stream(certificates).anyMatch(certificate -> certificate != null);
    }

}
