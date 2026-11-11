package ai.generalcontracts.startup;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import static org.assertj.core.api.Assertions.assertThat;

import ai.generalcontracts.chain.ChainRpcClient;
import ai.generalcontracts.chain.ChainStatus;
import ai.generalcontracts.gateway.filter.CorrelationIdFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import ai.generalcontracts.startup.repository.AssetEntitlementRepository;
import ai.generalcontracts.startup.service.OrderService;
import java.math.BigInteger;
import java.security.cert.X509Certificate;
import java.util.Base64;
import java.util.List;
import javax.security.auth.x500.X500Principal;
import java.nio.charset.StandardCharsets;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * Story 5.11 end-to-end: POST /api/auth/getAccessToken through the real filter
 * chain. The minted token is then replayed as a Bearer credential against the
 * real local-profile decoder — proving the issued JWT satisfies the same
 * signature/claim validation every other caller faces. No decoder mocking:
 * the test profile's local decoder resolves the app's signing key pair.
 */
@SpringBootTest(
    properties = {
        "management.health.mongo.enabled=false",
        "spring.mongodb.uri=mongodb://127.0.0.1:1/health-test?directConnection=true",
        "spring.mongodb.ssl.enabled=false"
    }
)
@ExtendWith(OutputCaptureExtension.class)
@ActiveProfiles("test")
class GetAccessTokenApiTest {

    private static final String ENDPOINT = "/api/auth/getAccessToken";
    private static final String CLIENT_ID = "application-client";
    private static final String CLIENT_SECRET = "access-token-test-secret";

    private MockMvc mockMvc;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @MockitoBean
    private OrderService orderService;

    @MockitoBean
    private AssetEntitlementRepository entitlementRepository;

    @MockitoBean
    private ChainRpcClient chainRpcClient;

    @BeforeEach
    void setUp() {
        when(orderService.getAll()).thenReturn(List.of());
        when(chainRpcClient.status()).thenReturn(new ChainStatus(BigInteger.valueOf(31337L), BigInteger.ONE));
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
            .addFilters(new CorrelationIdFilter())
            .apply(org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity())
            .build();
    }

    // ---------------------------------------------------------------
    // Happy path: 200 + RFC-shaped response + minted token authenticates
    // ---------------------------------------------------------------

    @Test
    void authorizedClientReceivesAUsableSignedToken() throws Exception {
        MvcResult result = requestToken(basic(CLIENT_ID, CLIENT_SECRET),
                "{\"clientId\":\"" + CLIENT_ID + "\",\"grantType\":\"client_credentials\"}")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.token_type").value("Bearer"))
            .andExpect(jsonPath("$.expires_in").value(259200))
            .andExpect(jsonPath("$.access_token").isString())
            .andReturn();

        String token = extractToken(result);

        // The issued token satisfies the real decoder + scope + mTLS gates.
        mockMvc.perform(get("/api/orders")
                .header("Authorization", "Bearer " + token)
                .with(trustedCertificate()))
            .andExpect(status().isOk());

        // Granted realm role reaches the user route...
        mockMvc.perform(get("/api/user/profile")
                .header("Authorization", "Bearer " + token)
                .with(trustedCertificate()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.subject").value(CLIENT_ID));

        // ...and the granted client role reaches the admin route.
        mockMvc.perform(get("/api/admin/status")
                .header("Authorization", "Bearer " + token)
                .with(trustedCertificate()))
            .andExpect(status().isOk());
    }

    @Test
    void requestedScopeSubsetLimitsTokenEntitlements() throws Exception {
        MvcResult result = requestToken(basic(CLIENT_ID, CLIENT_SECRET),
                "{\"clientId\":\"" + CLIENT_ID + "\",\"grantType\":\"client_credentials\","
                    + "\"scope\":\"CHAIN_STATUS_READ\"}")
            .andExpect(status().isOk())
            .andReturn();

        String token = extractToken(result);

        mockMvc.perform(get("/api/chain/status")
                .header("Authorization", "Bearer " + token)
                .with(trustedCertificate()))
            .andExpect(status().isOk());
        mockMvc.perform(get("/api/orders")
                .header("Authorization", "Bearer " + token)
                .with(trustedCertificate()))
            .andExpect(status().isForbidden());
    }

    // ---------------------------------------------------------------
    // Client authentication failures -> 401 invalid_client
    // ---------------------------------------------------------------

    @Test
    void missingAuthorizationHeaderIsRejectedWithBasicChallenge() throws Exception {
        requestToken(null,
                "{\"clientId\":\"" + CLIENT_ID + "\",\"grantType\":\"client_credentials\"}")
            .andExpect(status().isUnauthorized())
            .andExpect(header().string("WWW-Authenticate",
                Matchers.startsWith("Basic realm=\"")))
            .andExpect(jsonPath("$.error").value("invalid_client"));
    }

    @Test
    void wrongSecretIsRejected() throws Exception {
        requestToken(basic(CLIENT_ID, "wrong-secret"),
                "{\"clientId\":\"" + CLIENT_ID + "\",\"grantType\":\"client_credentials\"}")
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error").value("invalid_client"));
    }

    @Test
    void unknownClientIsRejected() throws Exception {
        requestToken(basic("ghost-client", CLIENT_SECRET),
                "{\"clientId\":\"ghost-client\",\"grantType\":\"client_credentials\"}")
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error").value("invalid_client"));
    }

    @Test
    void mismatchedBodyClientIdIsRejected() throws Exception {
        requestToken(basic(CLIENT_ID, CLIENT_SECRET),
                "{\"clientId\":\"other-client\",\"grantType\":\"client_credentials\"}")
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error").value("invalid_client"));
    }

    // ---------------------------------------------------------------
    // Request validation -> 400
    // ---------------------------------------------------------------

    @Test
    void unsupportedGrantTypeIsRejected() throws Exception {
        requestToken(basic(CLIENT_ID, CLIENT_SECRET),
                "{\"clientId\":\"" + CLIENT_ID + "\",\"grantType\":\"password\"}")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error").value("invalid_grant"));
    }

    @Test
    void ungrantedScopeIsRejected() throws Exception {
        requestToken(basic(CLIENT_ID, CLIENT_SECRET),
                "{\"clientId\":\"" + CLIENT_ID + "\",\"grantType\":\"client_credentials\","
                    + "\"scope\":\"OPS_READ\"}")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error").value("invalid_scope"));
    }

    @Test
    void malformedPayloadIsRejected() throws Exception {
        requestToken(basic(CLIENT_ID, CLIENT_SECRET), "{\"grantType\":\"client_credentials\"}")
            .andExpect(status().isBadRequest());
    }

    // ---------------------------------------------------------------
    // Confidentiality: secrets and tokens never appear in output
    // ---------------------------------------------------------------

    @Test
    void secretsAreNotLeakedInResponsesOrLogs(CapturedOutput output) throws Exception {
        requestToken(basic(CLIENT_ID, "wrong-secret-value"),
                "{\"clientId\":\"" + CLIENT_ID + "\",\"grantType\":\"client_credentials\"}")
            .andExpect(status().isUnauthorized())
            .andExpect(content().string(Matchers.not(Matchers.containsString("wrong-secret-value"))));

        MvcResult result = requestToken(basic(CLIENT_ID, CLIENT_SECRET),
                "{\"clientId\":\"" + CLIENT_ID + "\",\"grantType\":\"client_credentials\"}")
            .andExpect(status().isOk())
            .andReturn();
        String token = extractToken(result);

        assertThat(output.getAll())
            .doesNotContain(CLIENT_SECRET)
            .doesNotContain("wrong-secret-value")
            .doesNotContain(token);
    }

    private static String extractToken(MvcResult result) throws Exception {
        return new ObjectMapper()
            .readTree(result.getResponse().getContentAsString())
            .get("access_token")
            .asText();
    }

    private org.springframework.test.web.servlet.ResultActions requestToken(
            String authorization, String body) throws Exception {
        var request = post(ENDPOINT).contentType(MediaType.APPLICATION_JSON).content(body);
        if (authorization != null) {
            request = request.header("Authorization", authorization);
        }
        return mockMvc.perform(request);
    }

    private static String basic(String clientId, String secret) {
        return "Basic " + Base64.getEncoder()
            .encodeToString((clientId + ':' + secret).getBytes(StandardCharsets.UTF_8));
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
