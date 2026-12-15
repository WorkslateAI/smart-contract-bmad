# Story 5.6 — Cover the OIDC security path with integration tests

**Status:** Done ? KeycloakOidcSecurityTest plus SecurityConfigurationTest cover the required matrix (public access, 401/403 paths, role access, wrong-issuer and expired-token rejection) against the test profile without a live Keycloak. Verified 2026-12.

As a development team,
I want automated tests exercising every authentication and authorization outcome,
so that the Keycloak integration's behavior is proven rather than assumed.

## Acceptance Criteria

- Tests cover: public endpoint access without a JWT; protected endpoint access without a JWT rejected with 401; valid JWT authentication; expired JWT rejection; invalid signature rejection; `ROLE_USER` access to `/api/user/**`; `ROLE_ADMIN` access to `/api/admin/**`; authenticated user with insufficient privileges rejected with 403; wrong-issuer token rejection.
- Tests run against the `test` profile without a live Keycloak — a mocked `JwtDecoder`, `spring-security-test` JWT mutators, or Keycloak Testcontainers are acceptable; the chosen approach is recorded in the test README or class documentation.
- Tests verify both realm-role and client-role claim mappings end to end: a token carrying `realm_access.roles: [user]` reaches the USER route, and `resource_access.workslate-api.roles: [admin]` reaches the ADMIN route.
- The failure-response assertions from Story 5.5 (status, JSON body shape, challenge header) are included.
- Existing security and utility tests, including `JwtTokenUtilityTest`, continue to pass; new tests are added to the current test suite structure rather than a parallel framework.
- Tests do not require committed credentials, keystores, or tokens; any test keys are generated in-test.

## Dependencies

- Stories 5.2–5.5 provide the decoder, converter, route policy, and failure responses under test.

## References

- Epic — [Change OIDC](../../epics/epic-05-changeOIDC.md), Implementation Requirements 8
- Security guidance — [Security baseline](../../security.md), Verification and CI gates
