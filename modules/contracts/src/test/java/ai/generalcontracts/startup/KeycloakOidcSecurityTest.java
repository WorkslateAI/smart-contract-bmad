package ai.generalcontracts.startup;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ai.generalcontracts.gateway.filter.CorrelationIdFilter;
import ai.generalcontracts.startup.repository.AssetEntitlementRepository;
import ai.generalcontracts.startup.service.OrderService;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import javax.security.auth.x500.X500Principal;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * Exercises the Keycloak OIDC security path end to end without a live Keycloak:
 * a mocked {@link JwtDecoder} stands in for the realm's signature/issuer/claim
 * validation (itself covered by JwtTokenUtilityTest and JwtPolicyValidatorTest),
 * while every request passes through the real filter chain, the real
 * {@code KeycloakJwtAuthenticationConverter} claim-to-authority mapping, the
 * mTLS gate, and the audited authorization managers — Story 5.6.
 */
@SpringBootTest(
    properties = {
        "management.health.mongo.enabled=false",
        "spring.mongodb.uri=mongodb://127.0.0.1:1/health-test?directConnection=true",
        "spring.mongodb.ssl.enabled=false"
    }
)
@ActiveProfiles("test")
class KeycloakOidcSecurityTest {

    private static final String ISSUER = "https://keycloak.test.invalid/realms/workslate";
    private static final String CLIENT_ID = "workslate-api";

    private MockMvc mockMvc;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private OrderService orderService;

    @MockitoBean
    private AssetEntitlementRepository entitlementRepository;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
            .addFilters(new CorrelationIdFilter())
            .apply(org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity())
            .build();
        lenient().doThrow(new BadJwtException("token rejected by the realm validator"))
            .when(jwtDecoder).decode(anyString());
    }

    @Test
    void publicRoutesAreReachableWithoutCredentials() throws Exception {
        mockMvc.perform(get("/actuator/health"))
            .andExpect(status().isOk());
        mockMvc.perform(get("/v3/api-docs"))
            .andExpect(status().isOk());
    }

    @Test
    void missingTokenIsRejectedWithChallengeHeaderAndGenericBody() throws Exception {
        mockMvc.perform(get("/api/user/profile"))
            .andExpect(status().isUnauthorized())
            .andExpect(content().json("{\"error\":\"unauthorized\"}"))
            .andExpect(header().string("WWW-Authenticate",
                Matchers.startsWith("Bearer realm=\"")))
            .andExpect(header().string("WWW-Authenticate",
                Matchers.containsString("workslate")));
    }

    @Test
    void malformedTokenIsRejectedWithoutLeakingTokenContents() throws Exception {
        mockMvc.perform(get("/api/user/profile")
                .header("Authorization", "Bearer not-a-jwt"))
            .andExpect(status().isUnauthorized())
            .andExpect(content().json("{\"error\":\"unauthorized\"}"))
            .andExpect(content().string(Matchers.not(
                Matchers.containsString("not-a-jwt"))));
    }

    @Test
    void expiredInvalidSignatureAndWrongIssuerTokensAreRejected() throws Exception {
        for (String token : new String[] {"expired-token", "forged-signature", "other-realm-token"}) {
            mockMvc.perform(get("/api/user/profile")
                    .header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(content().json("{\"error\":\"unauthorized\"}"));
        }
    }

    @Test
    void realmUserRoleReachesTheUserRouteButNotTheAdminRoute() throws Exception {
        stubToken("user-token", keycloakJwt("user-subject",
            Map.of("roles", List.of("user")), null));

        mockMvc.perform(get("/api/user/profile")
                .header("Authorization", "Bearer user-token")
                .with(trustedCertificate()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.subject").value("user-subject"));

        mockMvc.perform(get("/api/admin/status")
                .header("Authorization", "Bearer user-token")
                .with(trustedCertificate()))
            .andExpect(status().isForbidden())
            .andExpect(content().json("{\"error\":\"forbidden\"}"));
    }

    @Test
    void clientAdminRoleReachesTheAdminRoute() throws Exception {
        stubToken("admin-token", keycloakJwt("admin-subject", null,
            Map.of(CLIENT_ID, Map.of("roles", List.of("admin")))));

        mockMvc.perform(get("/api/admin/status")
                .header("Authorization", "Bearer admin-token")
                .with(trustedCertificate()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.subject").value("admin-subject"));

        mockMvc.perform(get("/api/user/profile")
                .header("Authorization", "Bearer admin-token")
                .with(trustedCertificate()))
            .andExpect(status().isForbidden());
    }

    @Test
    void authenticatedCallerWithoutRolesIsForbiddenOnRoleRoutes() throws Exception {
        stubToken("no-roles-token", keycloakJwt("plain-subject", null, null));

        mockMvc.perform(get("/api/user/profile")
                .header("Authorization", "Bearer no-roles-token")
                .with(trustedCertificate()))
            .andExpect(status().isForbidden())
            .andExpect(content().json("{\"error\":\"forbidden\"}"));
    }

    @Test
    void authenticatedCallerWithoutClientCertificateIsAllowedWhenSslIsOff() throws Exception {
        // server.ssl.enabled=false in the test profile disables the mTLS gate;
        // the cert requirement itself is covered by PKI e2e tooling and
        // ClientCertificateFilterTest.
        stubToken("user-token", keycloakJwt("user-subject",
            Map.of("roles", List.of("user")), null));

        mockMvc.perform(get("/api/user/profile")
                .header("Authorization", "Bearer user-token"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.subject").value("user-subject"));
    }

    @Test
    void unlistedRoutesRemainDeniedForAuthenticatedCallers() throws Exception {
        stubToken("user-token", keycloakJwt("user-subject",
            Map.of("roles", List.of("user")), null));

        mockMvc.perform(get("/unlisted")
                .header("Authorization", "Bearer user-token")
                .with(trustedCertificate()))
            .andExpect(status().isForbidden());
    }

    private void stubToken(String tokenValue, Jwt jwt) {
        doReturn(jwt).when(jwtDecoder).decode(tokenValue);
    }

    private static Jwt keycloakJwt(String subject,
            Map<String, Object> realmAccess, Map<String, Object> resourceAccess) {
        Instant now = Instant.now();
        Jwt.Builder builder = Jwt.withTokenValue("synthetic-keycloak-token")
            .header("alg", "RS256")
            .header("typ", "at+jwt")
            .issuer(ISSUER)
            .audience(List.of(CLIENT_ID, "account"))
            .subject(subject)
            .issuedAt(now)
            .expiresAt(now.plusSeconds(300));
        if (realmAccess != null) {
            builder.claim("realm_access", realmAccess);
        }
        if (resourceAccess != null) {
            builder.claim("resource_access", resourceAccess);
        }
        return builder.build();
    }

    private RequestPostProcessor trustedCertificate() {
        X509Certificate certificate = Mockito.mock(X509Certificate.class);
        when(certificate.getSubjectX500Principal()).thenReturn(new X500Principal("CN=test-client"));
        return request -> {
            request.setAttribute("jakarta.servlet.request.X509Certificate",
                new X509Certificate[] {certificate});
            return request;
        };
    }
}
