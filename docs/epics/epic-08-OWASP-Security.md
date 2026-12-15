# EPIC-08: OWASP Security Hardening for the Generated MCP Server

## 1. Epic Overview

**Epic ID:** EPIC-08  
**Epic Name:** OWASP Security Hardening — Dynamic MCP Server  
**Priority:** Critical  
**Category:** Application Security / Security Architecture  
**Status:** Done - All 12 stories evidence-verified complete: threat model, egress/ingest hardening, bounded parsing and execution, inbound authentication, OAuth2 token-endpoint validation, insecure-configuration enforcement, dependency gates with published SECURITY.md (8.9), canary redaction sweep with a real reflected-credential leak found and fixed (8.10), trust-boundary ownership, and the hostile-corpus end-to-end verification suite (8.12, 19/19 green). Final reconciliation 2026-12.
**Baseline:** OWASP Top 10 (2021) + OWASP API Security Top 10 (2023)  
**Component:** `mcp-server` (Python, FastMCP)  
**Threat Model Scope:** Untrusted OpenAPI specs, untrusted MCP clients, hostile upstream APIs

### 1.1 Business Objective

Harden the dynamically generated MCP server from Epic 6 against the OWASP Top
10 risk categories that apply to a service that (a) ingests an operator- or
third-party-supplied OpenAPI document, (b) exposes generated tools to MCP
clients over STDIO or streamable HTTP, and (c) forwards authenticated requests
to an upstream REST API.

The server already carries a meaningful security posture — `yaml.safe_load`
spec parsing, a 10 MiB spec cap, local-only `$ref` resolution, credential
resolution through env/mounted secrets as `SecretStr`, a deny-by-default
authorization policy with constant-time confirmation tokens, sanitized error
surfaces, and structured logging without secrets. This epic closes the gaps an
OWASP review finds in that surface: SSRF during spec fetch and upstream
redirects, unbounded parser/model recursion, spec-driven regular expressions
(ReDoS), unbounded upstream response bodies, an unauthenticated HTTP transport,
spec-controlled OAuth2 token endpoints, insecure-configuration footguns, and
missing supply-chain and secret-leakage gates.

The epic's outcome: every identified control gap is either fixed, explicitly
documented as an accepted risk with a compensating control, or covered by an
automated regression test.

### 1.2 Attacker Model

Three adversary classes are in scope:

1. **Malicious or careless spec author.** The OpenAPI document is input to the
   server. It can contain hostile `$ref` graphs, catastrophic `pattern`
   regexes, absurd constraint magnitudes, OAuth2 `tokenUrl` values pointing at
   attacker infrastructure, and `servers` URLs used for phishing-style tool
   descriptions.
2. **Untrusted MCP client.** In HTTP transport mode the port is reachable by
   anyone who can route to it; today no inbound authentication is required. A
   caller can send oversized arguments, invalid types, and — with bearer
   passthrough disabled — cause upstream calls carrying server-side
   credentials.
3. **Hostile upstream API.** The upstream can return oversized bodies,
   redirects to internal addresses, malformed JSON, and credential-echoing
   error payloads that must not reach MCP callers or logs.

Out of scope: compromise of the host/container itself, and the Spring-side
controls already delivered in EPIC-01 (mTLS, JWT, RBAC, CSP).

---

## 2. Trust Boundaries and Security Requirements

### 2.1 Boundary A — Spec Ingestion (`parsing.loader`)

Requirements:

1. Remote spec fetch (`MCP_SPEC_SOURCE` URL) must default to HTTPS; `http://`
   requires an explicit insecure opt-in flag.
2. Remote fetch must apply an egress policy: configurable host allowlist
   (`MCP_SPEC_ALLOWED_HOSTS`) and optional blocking of private/loopback/reserved
   IP ranges after DNS resolution (`MCP_SPEC_BLOCK_PRIVATE_IPS`, default true
   for URL sources).
3. Redirects during spec fetch must be bounded (max 3) and must not cross the
   configured allowlist.
4. The 10 MiB cap must be enforced while streaming the body, not only after a
   full `response.content` materialization.
5. File-based spec sources must be documented as operator-trusted input; no
   client-reachable path must ever control the source.
6. Optional integrity pinning: `MCP_SPEC_SHA256` verifies the fetched document
   before validation.
7. YAML parsing stays `safe_load`; document it as a control in the threat model.

### 2.2 Boundary B — Parser and Model Generation (`parsing.*`, `generation.arguments`)

Requirements:

1. `$ref` resolution must bound chain depth and total resolved nodes; a hostile
   spec must fail with `SpecLoadError`, never `RecursionError`.
2. Document/schema nesting depth must be capped (default 64) during parse and
   during dynamic model construction.
3. Spec-declared `pattern` strings must pass a catastrophic-backtracking check
   before they reach a Pydantic constraint; unsafe patterns are rejected at
   parse time with `SpecLoadError`.
4. Constraint magnitudes (`maxLength`, `maxItems`, `maxProperties`, numeric
   bounds, `enum` cardinality) must be clamped to configured ceilings so a spec
   cannot force pathological allocations.
5. Tool/field name sanitization stays deterministic; generated model names must
   not allow collisions that silently merge two distinct schemas.

### 2.3 Boundary C — Upstream Execution (`execution.*`)

Requirements:

1. Upstream responses must be read with a configurable byte ceiling
   (`MCP_MAX_RESPONSE_BYTES`, default 8 MiB); over-limit responses fail with a
   typed error — never an unbounded in-memory body.
2. Redirect handling on upstream calls must be bounded (`max_redirects`) and
   must never forward `Authorization` or cookie credentials to a different
   origin; cross-origin redirect is either rejected or stripped of
   credentials — the chosen behavior is documented.
3. Path/query/header/cookie serialization keeps path-segment quoting
   (`quote(..., safe="")`); header and cookie values must reject CR/LF before
   they reach httpx.
4. Request-body size implied by arguments must be bounded by schema maxLength/
   maxItems ceilings plus a global `MCP_MAX_REQUEST_BYTES` ceiling.
5. Error excerpts stay bounded (existing 300-byte sanitize) and must be
   covered by a test proving no credential or secret value appears in any
   error surface.

### 2.4 Boundary D — MCP Client Surface (`transport.*`, `generation.tools`)

Requirements:

1. Streamable-HTTP transport must support inbound authentication:
   `MCP_REQUIRE_INBOUND_AUTH=true` requires a bearer credential verified
   against `MCP_INBOUND_TOKEN` (or a configured FastMCP auth provider); without
   it every tool call — including resources and prompts — is rejected.
2. When inbound auth is disabled, startup must log a loud warning and the
   HTTP bind default must be documented as development-only.
3. `/health/*` routes stay unauthenticated; `/metrics` must be behind the
   same inbound-auth gate or an explicit `MCP_METRICS_PUBLIC` opt-in.
4. Pydantic validation errors returned to callers must not echo raw argument
   values — only field names, locations, and error types.
5. STDIO transport is documented as inheriting the trust of the launching
   process; no network listener is opened in STDIO mode.

### 2.5 Credentials and Tokens (`security.*`)

Requirements:

1. OAuth2 `tokenUrl` taken from the spec must be validated: HTTPS required,
   and match an optional `MCP_OAUTH2_ALLOWED_TOKEN_HOSTS` list when set; env
   override (`MCP_CRED_*_TOKEN_URL`) takes precedence (existing behavior).
2. Cached OAuth2 access tokens must not be stored as plain `str` on a
   long-lived object in a way that surfaces in repr/debug dumps; keep
   `SecretStr` discipline end to end.
3. Secret-file resolution must warn when the referenced file has
   world-readable permissions where the OS exposes that check.
4. `MCP_BEARER_PASSTHROUGH` behavior must be documented: caller tokens are
   replayed upstream verbatim; combined with Boundary D auth the passthrough
   header is the inbound credential.
5. No credential material may appear in logs, errors, resources
   (`openapi://spec`, `openapi://tools`), or tool outputs — proven by an
   automated redaction sweep.

### 2.6 Secure Configuration (`config.settings`)

Requirements:

1. Startup must emit explicit warnings for: `MCP_TLS_INSECURE=true`,
   `http://` upstream base URL, `http://` spec source, `0.0.0.0` bind without
   inbound auth, and `default_write=allow` in the authz policy.
2. A `MCP_SECURITY_STRICT=true` mode must turn those warnings into startup
   failures for production deployments.
3. `.env` file usage must be documented; `extra="ignore"` behavior for
   misspelled `MCP_*` variables must be called out in the ops guide.
4. `confirmation_token` must be required when any rule or extension produces
   `confirm` decisions; startup fails if gated operations exist with no token
   configured (currently discovered only at call time).

### 2.7 Logging, Errors, and Information Disclosure

Requirements:

1. `logger.exception` paths must be audited to ensure tracebacks cannot carry
   secret values into logs (locals are not rendered by the JSON formatter —
   verify and document).
2. `openapi://spec` sanitization must additionally strip `externalDocs` URLs
   and description-embedded contact URLs when a deployment flags internal
   hostnames as sensitive.
3. All authz denials, inbound-auth failures, and SSRF-policy rejections must
   log structured `event` fields for audit.
4. Error surfaces stay generic; add regression tests asserting no stack
   traces, file paths, env var values, or header values reach MCP callers.

### 2.8 Dependency and Supply-Chain Gates

Requirements:

1. `pip-audit` (or equivalent) runs in CI on the pinned dependency set;
   findings are triaged and documented.
2. Ruff `S` rules already enabled must stay clean; any `noqa: Sxxx` must carry
   a justification comment (existing `S104` on `http_host` is the model).
3. A `SECURITY.md` documents supported versions, reporting process, and the
   threat model summary.
4. Dependency pins in `pyproject.toml` must retain upper bounds; new
   dependencies require a security-review note in the PR.

---

## 3. OWASP Top 10 Mapping

| OWASP 2021 | Control in This Epic |
|---|---|
| A01 Broken Access Control | Inbound auth on HTTP transport (2.4), deny-by-default policy (existing), confirmation gating |
| A02 Cryptographic Failures | HTTPS-only spec fetch, TLS config validation, secret-file permissions (2.1, 2.5, 2.6) |
| A03 Injection | Path/query quoting (existing), header/cookie CRLF rejection, spec-driven `pattern` ReDoS check (2.2, 2.3) |
| A04 Insecure Design | Threat model + secure defaults + strict mode (2.6), documented accepted risks |
| A05 Security Misconfiguration | Startup warnings, strict mode, metrics-route gating, `.env` guidance (2.4, 2.6) |
| A06 Vulnerable & Outdated Components | pip-audit gate, pin discipline, S-rule lint (2.8) |
| A07 Identification & Authn Failures | Inbound bearer verification, constant-time confirmation token (existing), passthrough documentation (2.4, 2.5) |
| A08 Software & Data Integrity Failures | Spec SHA-256 pinning, safe YAML parse, spec validation before tool surface (2.1) |
| A09 Logging & Monitoring Failures | Structured authz/auth events, redaction sweep, audit log completeness (2.7) |
| A10 SSRF | Spec-fetch egress policy, redirect bounds, OAuth2 tokenUrl validation, upstream redirect credential stripping (2.1, 2.3, 2.5) |

---

## 4. Acceptance Criteria

### AC-01: Spec Fetch SSRF Controls
- HTTPS required for remote specs unless explicit insecure flag is set.
- Host allowlist and private-IP blocking work after DNS resolution, including
  across redirects.
- Body size enforced during streaming; pinned SHA-256 verified before parse.
- SSRF attempts (loopback, link-local, redirect to private IP) fail closed.

### AC-02: Parser and Model Bounds
- Hostile `$ref` graphs terminate in `SpecLoadError`, never recursion crashes.
- Nesting depth, resolved-node count, and constraint magnitudes are capped.
- Catastrophic `pattern` regexes are rejected at parse time.

### AC-03: Upstream Execution Safety
- Responses over `MCP_MAX_RESPONSE_BYTES` fail with a typed error.
- Redirects are bounded; credentials never cross origins on redirect.
- Header/cookie argument values containing CR or LF are rejected.
- Request bodies respect the global byte ceiling.

### AC-04: Inbound Authentication
- With `MCP_REQUIRE_INBOUND_AUTH=true`, unauthenticated HTTP calls to tools,
  resources, and prompts are rejected.
- `/health/*` remains reachable; `/metrics` obeys the configured policy.
- STDIO mode requires no inbound auth and opens no listener.

### AC-05: Credential Hygiene
- Spec-supplied OAuth2 `tokenUrl` is validated (HTTPS, optional host list).
- No secret material appears in logs, errors, resources, or tool outputs —
  proven by the automated redaction sweep.
- Confirmation-token comparison remains constant-time.

### AC-06: Secure Configuration
- Startup warnings fire for every documented insecure combination.
- `MCP_SECURITY_STRICT=true` fails startup on any of them.
- Gated operations with no configured confirmation token fail at startup.

### AC-07: Information Disclosure
- Sanitized spec resource strips servers, credential-bearing scheme details,
  and flagged external URLs.
- Error surfaces contain only typed codes and generic messages.
- Validation errors do not echo caller-supplied values.

### AC-08: Security Gates and Tests
- pip-audit (or equivalent) runs in CI; zero un-triaged findings.
- All `noqa` suppressions on `S` rules carry justifications.
- `SECURITY.md` exists with reporting and version-support policy.
- Automated tests cover every control above, including the hostile-spec
  corpus and secret-leakage sweep.

---

## 5. Non-Functional Requirements

| Category | Requirement |
|---|---|
| Fail-closed | Every security control fails closed — reject, never warn-and-continue, on policy violation (except documented startup warnings in non-strict mode) |
| Configurability | All limits, allowlists, and gates are `MCP_*` environment-driven |
| Performance | Bounds checks add no measurable latency to the hot path (per-call work stays O(input size)) |
| Compatibility | Existing tool surface, error taxonomy, and authz policy format remain unchanged for already-secure deployments |
| Observability | Every rejection emits a structured log event with correlation id |
| Documentation | Threat model, trust boundaries, accepted risks, and operator checklist published under `docs/` |

---

## 6. Implementation Constraints

1. No changes to the generated tool contract: tool names, argument models, and
   error codes stay stable.
2. Reuse `SpecLoadError`, `ConfigurationError`, `AuthorizationDenied`, and the
   existing taxonomy for new rejections — introduce new codes only when the
   surface genuinely differs.
3. Keep `yaml.safe_load`, local-only `$ref`, and `SecretStr` discipline —
   these are confirmed controls, not negotiable.
4. Prefer stdlib/existing dependencies (httpx, pydantic) over new libraries;
   any new dependency needs a justification note.
5. `MCP_*` configuration additions must follow the existing pydantic-settings
   conventions and `.env` support.
6. Security bounds must be enforced as close to the trust boundary as
   possible (parse time for spec risks, request-build time for argument
   risks), not deferred to upstream behavior.
7. Default posture: secure. Insecure relaxations require explicit opt-in
   flags and produce warnings.
8. Tests use pytest/pytest-asyncio/respx consistent with the existing suite;
   the hostile-spec corpus lives under `tests/fixtures/security/`.

---

## 7. Definition of Done

The epic is complete when:

- Remote spec fetch is constrained by scheme, allowlist, redirect bounds,
  streaming size cap, and optional integrity pinning.
- Parser and model generation cannot be crashed by hostile spec input.
- Spec-supplied regexes and constraint magnitudes are vetted before use.
- Upstream responses are byte-bounded and redirects are credential-safe.
- HTTP transport supports enforced inbound authentication; STDIO is
  documented.
- OAuth2 token endpoints from specs are validated; token caching keeps
  `SecretStr` discipline.
- Strict mode fails startup on insecure configuration.
- Automated tests prove no secret material reaches logs, errors, resources,
  or tool output.
- The hostile-spec regression corpus passes: every attack fixture produces a
  typed rejection, not a crash or a bypass.
- CI dependency scanning reports zero un-triaged findings.
- `SECURITY.md` and the operator security checklist are published.
