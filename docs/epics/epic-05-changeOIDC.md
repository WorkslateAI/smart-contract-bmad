## EPIC05: Integration of Keycloak for Centralized Authentication and Authorization

**Status:** Done - all 11 stories resolved: 10 evidence-verified complete (resource server, JWT validation, role mapping, route authorization, failure semantics, matrix tests, documentation, JWK rotation, access-token facade) and Story 5.9 closed as descoped by owner decision 2026-12-15 (live-realm verification not required; mock-based matrix and unit coverage stand). Final reconciliation 2026-12.

## Objective
Modify the existing Spring Boot application to integrate with Keycloak for centralized authentication and authorization.

**Keycloak Configuration:**
- Keycloak Server: `http://localhost:7090`
- Authentication Protocol: OpenID Connect (OIDC)
- Integration: Spring Security OAuth2 Resource Server
- Token Format: JWT
- Communication: REST / HTTP

## Implementation Requirements

### 1. Analyze Existing Application
- Inspect the existing Spring Boot architecture, dependencies, security configuration, and REST controllers.
- Identify existing authentication and authorization mechanisms.
- Preserve existing business logic and API contracts.
- Avoid unnecessary architectural changes.

### 2. Configure Keycloak
Configure the application to connect to Keycloak using externalized properties.

```yaml
spring:
  security:
    oauth2:
      resourceserver:
        jwt:
          issuer-uri: http://localhost:7090/realms/workslate
```

Assume the following Keycloak configuration:
- Realm: `workslate`
- Server Port: `7090`
- Protocol: OpenID Connect
- Client: `workslate-api`
- JWT-based authentication.

Make realm and client configuration configurable through environment variables.

### 3. Implement Spring Security
- Integrate Spring Security OAuth2 Resource Server.
- Configure JWT validation.
- Validate token signature, issuer, and expiration.
- Implement role-based access control (RBAC).
- Extract realm roles and client roles from JWT claims.
- Map Keycloak roles to Spring Security authorities.
- Configure stateless session management.
- Disable CSRF for stateless REST APIs.
- Configure appropriate CORS policies.

### 4. Authorization Rules

Implement the following security policies:

| Endpoint | Access |
|---|---|
| `/api/v3/api-docs/**` | Public |
| `/api/user/**` | USER |
| `/api/admin/**` | ADMIN |
| `/actuator/health` | Public |
| All other endpoints | Authenticated |

### 5. JWT Role Extraction
Implement a custom JWT authentication converter to:
- Extract `realm_access.roles`.
- Extract `resource_access.<client-id>.roles`.
- Convert roles into Spring Security `GrantedAuthority`.
- Prefix roles with `ROLE_` where appropriate.
- Avoid duplicate authorities.

### 6. Security Configuration
Create or update:
- `SecurityConfiguration.java`
- `JwtAuthenticationConverter.java`
- `application.yaml`
- `application-local.yaml`
- `application-prod.yaml`
- `application-test.yaml`
- Gradle dependencies.

Use Spring Security's modern `SecurityFilterChain` configuration instead of deprecated `WebSecurityConfigurerAdapter`.

### 7. Error Handling
Implement standardized authentication and authorization responses:

- HTTP 401: Missing, expired, or invalid JWT.
- HTTP 403: Authenticated user without sufficient permissions.
- Avoid exposing internal security exceptions or sensitive information.

### 8. Testing
Implement integration tests covering:

- Public endpoint access without JWT.
- Protected endpoint access without JWT.
- Valid JWT authentication.
- Expired JWT rejection.
- Invalid JWT signature rejection.
- USER role authorization.
- ADMIN role authorization.
- Insufficient privilege rejection.
- Invalid issuer rejection.

Use appropriate mocks or Keycloak Testcontainers where practical.

### 9. Documentation
Update README with:
- Keycloak connection details.
- Realm and client configuration.
- Required environment variables.
- How to obtain an access token.
- How to invoke secured APIs using Bearer tokens.
- How to configure roles in Keycloak.

## Constraints
1. Preserve existing application functionality.
2. Follow SOLID principles and dependency inversion.
3. Keep security configuration modular and maintainable.
4. Do not hardcode credentials, secrets, or tokens.
5. Do not introduce unnecessary dependencies.
6. Follow the existing Java and Spring Boot versions.
7. Ensure backward compatibility wherever possible.

## Expected Deliverables
1. Updated Spring Security configuration.
2. Keycloak JWT integration.
3. Role-based authorization.
4. Updated application configuration.
5. Unit and integration tests.
6. Updated technical documentation.

## Acceptance Criteria
The application must successfully authenticate JWT access tokens issued by Keycloak running on port 7090, validate their integrity, and enforce role-based access control across protected REST endpoints.