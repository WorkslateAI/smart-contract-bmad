package ai.generalcontracts.startup.security;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

/**
 * The single authoritative JWT-to-authentication conversion for the resource
 * server. Delegates to {@link JwtAuthenticationConverter} so the existing
 * {@code SCOPE_*} authorities and the {@code sub} principal are preserved,
 * then merges Keycloak {@code realm_access.roles} and
 * {@code resource_access.<client-id>.roles} as {@code ROLE_*} authorities.
 * Missing or malformed role blocks contribute an empty role set — token
 * validity is the decoder's validator chain's decision, not this converter's.
 */
@Component
public class KeycloakJwtAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    private static final String ROLE_PREFIX = "ROLE_";

    private final String clientId;
    private final JwtAuthenticationConverter delegate = new JwtAuthenticationConverter();

    public KeycloakJwtAuthenticationConverter(@Value("${keycloak.client-id:workslate-api}") String clientId) {
        this.clientId = clientId;
        this.delegate.setPrincipalClaimName("sub");
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        AbstractAuthenticationToken token = delegate.convert(jwt);
        Set<GrantedAuthority> authorities = new LinkedHashSet<>(token.getAuthorities());
        rolesFrom(claimMap(jwt, "realm_access"))
                .forEach(role -> authorities.add(roleAuthority(role)));
        rolesFrom(claimMap(claimMap(jwt, "resource_access"), clientId))
                .forEach(role -> authorities.add(roleAuthority(role)));
        return new JwtAuthenticationToken(jwt, authorities, token.getName());
    }

    private static GrantedAuthority roleAuthority(String role) {
        String normalized = role.startsWith(ROLE_PREFIX) ? role.substring(ROLE_PREFIX.length()) : role;
        return new SimpleGrantedAuthority(ROLE_PREFIX + normalized.toUpperCase(Locale.ROOT));
    }

    private static Map<String, Object> claimMap(Map<String, Object> claims, String name) {
        Object claim = claims.get(name);
        if (claim instanceof Map<?, ?> map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> cast = (Map<String, Object>) map;
            return cast;
        }
        return Map.of();
    }

    private static Map<String, Object> claimMap(Jwt jwt, String name) {
        return claimMap(jwt.getClaims(), name);
    }

    private static List<String> rolesFrom(Map<String, Object> block) {
        Object roles = block.get("roles");
        if (roles instanceof Collection<?> collection) {
            return collection.stream()
                    .filter(String.class::isInstance)
                    .map(String.class::cast)
                    .toList();
        }
        return List.of();
    }
}
