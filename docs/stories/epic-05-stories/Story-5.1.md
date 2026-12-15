# Story 5.1 — Externalize the Keycloak OIDC connection configuration

**Status:** Done ? OAuth2 Resource Server/Nimbus dependencies in the Gradle build; issuer-uri externalized with local default http://localhost:7090/realms/workslate; Keycloak service in compose. Verified 2026-12.

As a platform engineer,
I want the Keycloak realm and client connection expressed entirely through externalized configuration,
so that the same build authenticates against different realms and environments without code changes.

## Acceptance Criteria

- The Gradle build provides the Spring Security OAuth2 Resource Server and JWT (Nimbus) support used by `JWTDecode` and `SecurityConfiguration`; no unnecessary dependencies are added beyond what the epic requires.
- `spring.security.jwt.issuer-uri` is wired so the resource server resolves the realm's OIDC discovery and JWK endpoints, with the local default `http://localhost:7090/realms/workslate` confined to the `local` profile.
- Keycloak server URL, port, realm, and client id (`workslate-api`) are configurable through environment variables following the existing `${ENV_VAR:default}` convention in `application.yaml` and `application-prod.yaml`.
- `application-prod.yaml` carries no localhost defaults; `application-test.yaml` resolves Keycloak settings suitable for mocked or containerized issuers.
- The application starts without contacting Keycloak at boot — signing-key resolution remains lazy at first token validation, matching the current `NimbusJwtDecoder` behavior.
- No credentials, client secrets, or tokens are hardcoded or committed; configuration follows the secret-handling rules in the security baseline.

## Open Decisions

- Decide whether to keep the existing `spring.security.jwt.issuer`/`audience` properties alongside the standard `spring.security.oauth2.resourceserver.jwt.*` keys or migrate to the standard keys entirely; record the choice in the README.
- Decide the environment-variable names for realm and client id (e.g. `KEYCLOAK_REALM`, `KEYCLOAK_CLIENT_ID`) and document them.

## Dependencies

- None. This is the configuration foundation for all other OIDC stories.

## References

- Epic — [Change OIDC](../../epics/epic-05-changeOIDC.md), Implementation Requirements 1–2
- Security guidance — [Security baseline](../../security.md), Secret handling and operations
