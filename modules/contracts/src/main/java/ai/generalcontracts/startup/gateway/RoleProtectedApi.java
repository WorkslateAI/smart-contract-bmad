package ai.generalcontracts.startup.gateway;

import java.security.Principal;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Minimal role-protected endpoints backing the OIDC route policy:
 * {@code /api/user/**} requires {@code ROLE_USER} and {@code /api/admin/**}
 * requires {@code ROLE_ADMIN}, granted from Keycloak realm or client roles by
 * {@code KeycloakJwtAuthenticationConverter}. Responses echo only the caller's
 * own verified subject — no principal, role, or claim data beyond that is
 * exposed.
 */
@RestController
public class RoleProtectedApi {

    @GetMapping("/api/user/profile")
    public Map<String, Object> userProfile(Principal principal) {
        return Map.of(
                "subject", principal.getName(),
                "route", "user"
        );
    }

    @GetMapping("/api/admin/status")
    public Map<String, Object> adminStatus(Principal principal) {
        return Map.of(
                "subject", principal.getName(),
                "route", "admin"
        );
    }
}
