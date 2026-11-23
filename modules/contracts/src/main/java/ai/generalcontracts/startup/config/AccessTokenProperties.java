package ai.generalcontracts.startup.config;

import jakarta.annotation.PostConstruct;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Configuration for the getAccessToken endpoint. The {@code clients} registry
 * is empty by default, which fails closed: no client credential exists, so no
 * token can be issued until a deployment provisions at least one entry.
 * Secrets arrive only through configuration (environment variables or the
 * secret store backing them), never through the request payload.
 */
@Component
@ConfigurationProperties(prefix = "spring.security.jwt.access-token")
public class AccessTokenProperties {

    /** Lifetime of issued tokens; also reported as expires_in. */
    private Duration tokenTtl = Duration.ofHours(72);

    /**
     * Key id stamped on issued tokens. It must match the {@code kid} under
     * which the signing key's public half is published in the configured
     * JWK set so resource servers can resolve it.
     */
    private String signingKeyId = "workslate-local-dev";

    /** Registered clients allowed to obtain tokens, keyed by client id. */
    private Map<String, ClientGrant> clients = new LinkedHashMap<>();

    /**
     * Fail fast at boot: a non-positive TTL would mint instantly-expired
     * tokens and a blank kid would stamp a kid the JWK set can never resolve
     * — both mint dead tokens while still answering 200.
     */
    @PostConstruct
    void validate() {
        if (!tokenTtl.isPositive()) {
            throw new IllegalStateException(
                    "spring.security.jwt.access-token.token-ttl must be positive");
        }
        if (!StringUtils.hasText(signingKeyId)) {
            throw new IllegalStateException(
                    "spring.security.jwt.access-token.signing-key-id must not be blank");
        }
    }

    public Duration getTokenTtl() {
        return tokenTtl;
    }

    public void setTokenTtl(Duration tokenTtl) {
        this.tokenTtl = tokenTtl;
    }

    public String getSigningKeyId() {
        return signingKeyId;
    }

    public void setSigningKeyId(String signingKeyId) {
        this.signingKeyId = signingKeyId;
    }

    public Map<String, ClientGrant> getClients() {
        return clients;
    }

    public void setClients(Map<String, ClientGrant> clients) {
        this.clients = clients;
    }

    /**
     * One registered client: its secret plus the scopes and roles it may
     * carry in issued tokens.
     */
    public static class ClientGrant {
        private String secret;
        private List<String> scopes = new ArrayList<>();
        private List<String> realmRoles = new ArrayList<>();
        private List<String> clientRoles = new ArrayList<>();
        /**
         * Tenant stamped as the {@code tenant_id} claim on issued tokens.
         * Blank falls back to the client id so tokens always carry a tenant.
         */
        private String tenantId;

        public String getSecret() {
            return secret;
        }

        public void setSecret(String secret) {
            this.secret = secret;
        }

        public List<String> getScopes() {
            return scopes;
        }

        public void setScopes(List<String> scopes) {
            this.scopes = scopes;
        }

        public List<String> getRealmRoles() {
            return realmRoles;
        }

        public void setRealmRoles(List<String> realmRoles) {
            this.realmRoles = realmRoles;
        }

        public List<String> getClientRoles() {
            return clientRoles;
        }

        public void setClientRoles(List<String> clientRoles) {
            this.clientRoles = clientRoles;
        }

        public String getTenantId() {
            return tenantId;
        }

        public void setTenantId(String tenantId) {
            this.tenantId = tenantId;
        }
    }
}
