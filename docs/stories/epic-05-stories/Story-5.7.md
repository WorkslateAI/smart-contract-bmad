# Story 5.7 — Document the Keycloak integration and secured API usage

**Status:** Done ? README and docs/security.md document the Keycloak server/realm/client expectations, required environment variables per profile, token acquisition, and the full authority-to-route table. Verified 2026-12.

As an operator or API consumer,
I want complete setup documentation for the Keycloak-backed authentication,
so that I can run the stack and call secured endpoints without reading source code.

## Acceptance Criteria

- The README documents the Keycloak server (`http://localhost:7090`), realm (`workslate`), and client (`workslate-api`) expectations, including how to create the realm, client, and the `user`/`admin` roles used by the route policy.
- Every required environment variable introduced by Story 5.1 is documented with its purpose and default per profile.
- Documentation explains how to obtain an access token (client-credentials or password grant against the realm's token endpoint) and how to call secured APIs with the `Authorization: Bearer` header.
- Documentation describes how realm roles and client roles map to the enforced `ROLE_USER`/`ROLE_ADMIN` authorities, and how the audience decision from Story 5.2 is configured in Keycloak.
- The resolved policy conflict from Story 5.4 is reflected in `docs/security.md` so the documented boundary matches the enforced boundary.
- No real credentials, secrets, or live tokens appear in documentation examples.

## Dependencies

- Stories 5.1–5.5 are complete so the documented behavior is final.

## References

- Epic — [Change OIDC](../../epics/epic-05-changeOIDC.md), Implementation Requirements 9
- Security guidance — [Security baseline](../../security.md), Secret handling and operations
