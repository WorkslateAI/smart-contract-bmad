# Story 5.3 — Map Keycloak realm and client roles to Spring authorities

**Status:** Done ? KeycloakJwtAuthenticationConverter extracts realm_access and resource_access roles with ROLE_ prefixing and deduplication against the configured client id; KeycloakJwtAuthenticationConverterTest verifies. Verified 2026-12.

As an API owner,
I want realm and client roles from the JWT converted into granted authorities,
so that route authorization can use the role model managed in Keycloak rather than hardcoded identities.

## Acceptance Criteria

- A dedicated `JwtAuthenticationConverter` implementation extracts `realm_access.roles` and `resource_access.<client-id>.roles` from the decoded JWT.
- The client id used for `resource_access` lookups is the configured client (`workslate-api`), not a literal in code.
- Extracted roles are prefixed with `ROLE_` where not already prefixed and deduplicated across realm and client role sets.
- Converted role authorities coexist with the scope-based authorities (`SCOPE_*`) already produced for existing routes; the converter merges rather than replaces them.
- Missing, empty, or malformed `realm_access`/`resource_access` claim blocks yield an empty role set — token validity is not affected.
- The converter is wired into `SecurityConfiguration`'s `oauth2ResourceServer` JWT configuration, replacing the current `JWTDecode.jwtAuthenticationConverter()` call only where the Keycloak mechanism applies.
- Unit tests cover both claim shapes, the `ROLE_` prefixing, deduplication, absent claim blocks, and coexistence with scope authorities.

## Dependencies

- Story 5.2 provides the validated `Jwt` this converter consumes.

## References

- Epic — [Change OIDC](../../epics/epic-05-changeOIDC.md), Implementation Requirements 5
- Security guidance — [Security baseline](../../security.md), Authentication and route policy
