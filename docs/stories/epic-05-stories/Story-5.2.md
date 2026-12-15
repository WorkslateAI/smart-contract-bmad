# Story 5.2 — Validate Keycloak-issued JWTs against the workslate realm

**Status:** Done ? JWTDecode/SecurityConfiguration implement JWK-endpoint signature validation with jwk-set-uri override, issuer/expiration/not-before/audience validation; SecurityConfigurationJwtDecoderTest and JwtPolicyValidatorTest verify. Verified 2026-12.

As an API owner,
I want bearer tokens cryptographically validated against the Keycloak `workslate` realm,
so that only access tokens issued by the configured identity provider can establish identity.

## Acceptance Criteria

- The `JwtDecoder` bean validates token signature using keys resolved from the realm's JWK endpoint, with a configurable `jwk-set-uri` override for environments where the issuer's front-channel URL differs from the application's internal URL.
- Token issuer, expiration, and not-before claims are validated; a token from any other realm or issuer is rejected.
- The existing `JWTDecode.jwtValidators` checks (audience, subject, expiration, `at+jwt`/`JWT` type) remain enforced on Keycloak-issued tokens, with audience bound to the configured client id `workslate-api` or an explicit audience property.
- There is a single decoder and validator chain — the Keycloak integration replaces or folds into the existing `app.security.jwt` wiring rather than creating a second, divergent validation path.
- Missing, malformed, expired, wrongly-signed, or wrong-issuer tokens are rejected before protected application logic runs.
- Validation failures return HTTP 401 and never leak tokens, keys, or internal exception details.

## Open Decisions

- Keycloak access tokens typically carry `aud: account` unless an audience mapper adds the client id; decide whether `workslate-api` is added via a Keycloak audience mapper or audience validation is relaxed for the client-id claim, and record the choice.

## Dependencies

- Story 5.1 establishes the externalized issuer, realm, and client configuration.

## References

- Epic — [Change OIDC](../../epics/epic-05-changeOIDC.md), Implementation Requirements 3
- Security guidance — [Security baseline](../../security.md), Authentication and route policy
