# Story 5.9 — Verify end-to-end authentication and RBAC against a running Keycloak realm

As a development team,
I want the application exercised against a live Keycloak instance on port 7090,
so that the epic's acceptance criterion — real Keycloak-issued JWTs authenticating and enforcing role-based access — is proven rather than inferred from mocks.

## Acceptance Criteria

- Keycloak runs on `http://localhost:7090` with the `workslate` realm, `workslate-api` client, and the `user`/`admin` roles documented in Story 5.7.
- The application authenticates a real access token obtained from the realm's token endpoint and validates its signature, issuer, and expiration.
- A token carrying the `user` role reaches a `/api/user/**` endpoint and is rejected from `/api/admin/**` with 403; a token carrying the `admin` role reaches `/api/admin/**`.
- Requests without a token receive 401; requests against public routes succeed without credentials.
- The mTLS and scope-based controls preserved from earlier epics still function alongside the Keycloak path in the same running instance.
- Verification evidence (commands and sanitized output) is recorded in the README or a validation note, consistent with Story 5.7's documentation.
- No real credentials, client secrets, or tokens appear in committed artifacts, logs, or evidence output.

## Dependencies

- Story 5.8 (refactor sweep) must be complete so the verified security layer is final.

## References

- Epic — [Change OIDC](../../epics/epic-05-changeOIDC.md), Acceptance Criteria
- Security guidance — [Security baseline](../../security.md), Verification and CI gates
