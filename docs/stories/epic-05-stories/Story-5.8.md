# Story 5.8 — Refactor sweep

**Status:** Done ? single security configuration path confirmed (SecurityConfiguration with no duplicated route matchers or redundant properties); cleanup did not weaken validation. Verified 2026-12.

As a development team,
I want the OIDC configuration, converter, and route policy reviewed and consolidated after the feature stories,
so that duplicated matchers and divergent security paths do not remain in the security layer.

## Acceptance Criteria

- Configuration and code from Stories 5.1–5.7 are inspected for duplicated route matchers, redundant properties (for example `spring.security.jwt.*` versus `spring.security.oauth2.resourceserver.jwt.*` carrying the same value), inconsistent defaults across profiles, and deferred cleanup.
- Agreed cleanup is completed without weakening signature, issuer, audience, or role validation, and without removing the mTLS, scope-based, or deny-by-default controls from earlier epics.
- The JWT conversion and validation path has a single authoritative implementation; `JWTDecode` and the Keycloak converter do not drift into two parallel mechanisms.
- The full test suite, including the Story 5.6 security tests, passes after cleanup.
- Documentation is updated wherever cleanup changed property names, matchers, or defaults.

## Dependencies

- Stories 5.1–5.7 must be complete.

## References

- Epic — [Change OIDC](../../epics/epic-05-changeOIDC.md), Constraints
