# Story 5.4 — Enforce role-based route policy, stateless sessions, and CORS

**Status:** Done ? SecurityConfiguration enforces the route policy (public health/docs, ROLE_USER/ROLE_ADMIN routes, deny-by-default elsewhere) with stateless sessions and externalized CORS; SecurityConfigurationTest covers the matrix. Verified 2026-12.

As an API owner,
I want the epic's authorization table enforced on the central security filter chain,
so that every route has an explicit, audited access decision driven by Keycloak roles.

## Acceptance Criteria

- `GET /api/v3/api-docs/**` and `GET /actuator/health` are reachable without credentials; the existing public docs and health routes remain reachable as well.
- `/api/user/**` requires `ROLE_USER`; `/api/admin/**` requires `ROLE_ADMIN`; authenticated callers without the role receive 403.
- Every other endpoint requires an authenticated principal — no route is reachable anonymously by omission.
- Session management remains `STATELESS`, CSRF remains disabled for the stateless REST API, and HTTP Basic, form login, logout, and request cache remain disabled.
- CORS is configured explicitly — allowed origins, methods, and headers externalized through environment variables, never `*` combined with credentials.
- Existing policies are preserved: the `SCOPE_*` requirements on `/api/orders`, `/api/chain/status`, and `/actuator/**`, the JWT-principal check on `/api/transfers`, the deny-all fallthrough for unlisted routes, the `ClientCertificateFilter` mTLS gate, and the security headers/CSP writers.
- Security configuration uses the modern `SecurityFilterChain` style already in place; no `WebSecurityConfigurerAdapter` is introduced.
- Authorization decisions continue to be audited through `SecurityAuditLogger`.

## Source Conflict

- `SecurityConfiguration` currently denies all unlisted routes (`anyRequest().denyAll()`) and enforces `SCOPE_*` authorities on existing `/api/**` routes, while the epic's table requires "all other endpoints: authenticated" and introduces `ROLE_USER`/`ROLE_ADMIN` policies on `/api/user/**` and `/api/admin/**` paths that do not exist yet. Reconcile deny-by-default with the epic's authenticated-by-default requirement — prefer keeping deny-by-default and adding explicit authenticated matchers for the new route families — and update `docs/security.md` to match the final policy.

## Dependencies

- Story 5.3 supplies the role authorities this policy enforces.

## References

- Epic — [Change OIDC](../../epics/epic-05-changeOIDC.md), Implementation Requirements 3–4 and 6
- Security guidance — [Security baseline](../../security.md), Authentication and route policy; Headers, CSP, and audit
