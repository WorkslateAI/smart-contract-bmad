package ai.generalcontracts.startup.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class KeycloakJwtAuthenticationConverterTest {

    private static final String CLIENT_ID = "workslate-api";

    private final KeycloakJwtAuthenticationConverter converter =
            new KeycloakJwtAuthenticationConverter(CLIENT_ID);

    @Test
    void mapsRealmRolesToUppercaseRoleAuthorities() {
        Jwt jwt = jwt(Map.of(
                "realm_access", Map.of("roles", List.of("user", "admin"))));

        AbstractAuthenticationToken token = converter.convert(jwt);

        assertThat(authorities(token)).contains("ROLE_USER", "ROLE_ADMIN");
        assertThat(token).isInstanceOf(JwtAuthenticationToken.class);
        assertThat(token.getName()).isEqualTo("subject-1");
    }

    @Test
    void mapsClientRolesForTheConfiguredClientIdOnly() {
        Jwt jwt = jwt(Map.of(
                "resource_access", Map.of(
                        CLIENT_ID, Map.of("roles", List.of("admin")),
                        "other-client", Map.of("roles", List.of("user")))));

        AbstractAuthenticationToken token = converter.convert(jwt);

        assertThat(authorities(token)).contains("ROLE_ADMIN");
        assertThat(authorities(token)).doesNotContain("ROLE_USER");
    }

    @Test
    void deduplicatesRolesAcrossRealmAndClientBlocks() {
        Jwt jwt = jwt(Map.of(
                "realm_access", Map.of("roles", List.of("user", "user")),
                "resource_access", Map.of(CLIENT_ID, Map.of("roles", List.of("user", "ROLE_USER")))));

        AbstractAuthenticationToken token = converter.convert(jwt);

        assertThat(authorities(token)).filteredOn("ROLE_USER"::equals).hasSize(1);
    }

    @Test
    void normalizesAlreadyPrefixedRolesToUppercase() {
        Jwt jwt = jwt(Map.of(
                "realm_access", Map.of("roles", List.of("ROLE_admin"))));

        AbstractAuthenticationToken token = converter.convert(jwt);

        assertThat(authorities(token)).contains("ROLE_ADMIN");
        assertThat(authorities(token)).doesNotContain("ROLE_ROLE_admin", "ROLE_ROLE_ADMIN");
    }

    @Test
    void yieldsAnEmptyRoleSetWhenRoleBlocksAreAbsentOrMalformed() {
        Jwt noClaims = jwt(Map.of());
        Jwt emptyBlocks = jwt(Map.of(
                "realm_access", Map.of(),
                "resource_access", Map.of(CLIENT_ID, Map.of("roles", List.of()))));
        Jwt malformedBlocks = jwt(Map.of(
                "realm_access", "not-a-map",
                "resource_access", Map.of(CLIENT_ID, Map.of("roles", "not-a-list"))));

        for (Jwt jwt : List.of(noClaims, emptyBlocks, malformedBlocks)) {
            AbstractAuthenticationToken token = converter.convert(jwt);
            assertThat(authorities(token))
                    .noneMatch(authority -> authority.startsWith("ROLE_"));
        }
    }

    @Test
    void mergesRolesWithScopeAuthoritiesInsteadOfReplacingThem() {
        Jwt jwt = jwt(Map.of(
                "scope", "ORDER_READ",
                "realm_access", Map.of("roles", List.of("user"))));

        AbstractAuthenticationToken token = converter.convert(jwt);

        assertThat(authorities(token)).contains("SCOPE_ORDER_READ", "ROLE_USER");
    }

    @Test
    void ignoresNonStringRoleEntries() {
        Jwt jwt = jwt(Map.of(
                "realm_access", Map.of("roles", List.of("user", 42, Map.of()))));

        AbstractAuthenticationToken token = converter.convert(jwt);

        assertThat(authorities(token)).contains("ROLE_USER");
        assertThat(authorities(token).stream()
                .filter(authority -> authority.startsWith("ROLE_")).count())
                .isEqualTo(1);
    }

    private static List<String> authorities(AbstractAuthenticationToken token) {
        return token.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
    }

    private static Jwt jwt(Map<String, Object> claims) {
        Instant now = Instant.now();
        Jwt.Builder builder = Jwt.withTokenValue("synthetic-test-token")
                .header("alg", "RS256")
                .header("typ", "at+jwt")
                .issuer("https://keycloak.example.invalid/realms/workslate")
                .subject("subject-1")
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300));
        claims.forEach(builder::claim);
        return builder.build();
    }
}
