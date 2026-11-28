# Threat Model — EPIC-08: OWASP Security Hardening (Generated MCP Server)

**Component:** `mcp-server` (Python ≥3.12, FastMCP 2.12.x)
**Scope:** Spec ingestion → parsing/model generation → upstream execution → MCP client surface
**Baseline:** OWASP Top 10 (2021) + OWASP API Security Top 10 (2023)

## 1. Assets

- Upstream API credentials (API keys, bearer tokens, OAuth2 client secrets, cached access tokens).
- The `MCP_CONFIRMATION_TOKEN` gate value.
- Server availability (CPU, memory, connection pool, event loop).
- Integrity of the generated tool surface (tool names, argument models, authz decisions).
- Internal hostnames/addresses reachable from the server's network position.

## 2. Adversary Model

| Adversary | Reaches | Goal |
|---|---|---|
| Malicious or careless spec author | `MCP_SPEC_SOURCE` document | Crash/DoS the server, plant ReDoS patterns, redirect credentials via `tokenUrl`, inflate tool surface |
| Untrusted MCP client | Tool calls over streamable HTTP (or a spawned STDIO channel) | Invoke tools without credentials, smuggle CRLF/oversized args, learn internal details via error surfaces |
| Hostile upstream API | Responses to upstream calls | Memory-exhaust the server, redirect to internal hosts, reflect secrets into logs/errors |

## 3. Trust Boundaries

| Boundary | Crosses | Primary risks |
|---|---|---|
| A — Spec ingestion (`parsing/loader.py`) | Local file / remote URL → parsed dict | SSRF, oversized fetch, integrity failure |
| B — Parser + model generation (`parsing/*`, `generation/arguments.py`) | Spec dict → normalized model → Pydantic models | Recursion DoS (`$ref`, nesting), ReDoS (`pattern`), magnitude abuse |
| C — Upstream execution (`execution/*`) | Prepared request → upstream API → response | Unbounded body, credential-forwarding redirects, CRLF smuggling |
| D — MCP client surface (`transport/*`, `generation/*`) | HTTP/STDIO caller → tools, resources, prompts | No inbound auth, info disclosure, metric exposure |

## 4. Confirmed Controls (pre-epic)

| Control | Location |
|---|---|
| `yaml.safe_load` only — no unsafe YAML constructors | `parsing/loader.py` |
| 10 MiB spec byte cap | `parsing/loader.py` (post-download; hardened to streamed enforcement) |
| Local-only `$ref`; circular refs → `x-circular-ref` marker | `parsing/resolver.py` |
| Credentials via env/mounted `*_FILE` as `SecretStr` | `security/credentials.py` |
| Deny-by-default authz; first-match rules | `security/policy.py` |
| Constant-time confirmation-token compare (`hmac.compare_digest`) | `security/policy.py` |
| Sanitized error taxonomy; generic client messages | `observability/errors.py`, `generation/tools.py` |
| Bounded log fields — no bodies/tokens | `observability/logging.py` |
| Spec resource strips `servers` + scheme details | `generation/resources.py` |
| Path params percent-encoded (`quote(safe="")`) | `execution/request.py` |
| Retry only on safe/idempotent methods | `execution/client.py` |

## 5. Gap Register (closed by this epic)

| Gap | OWASP | Severity | Story |
|---|---|---|---|
| Spec URL fetch: any scheme/host, unbounded redirects, size checked post-download, no integrity pin | A10, A08 | High | 8.2 |
| Unbounded `$ref` chain depth / resolved-node count / doc nesting | A04 | High | 8.3 |
| Spec `pattern` → Pydantic regex (ReDoS); unclamped constraint magnitudes | A03, A04 | High | 8.4 |
| `response.content` unbounded; `follow_redirects=True` forwards credentials cross-origin; CR/LF in header/cookie args; no request-body ceiling | A10, A02 | High | 8.5 |
| HTTP transport has no inbound auth; `/metrics` open | A01, A07 | Critical | 8.6 |
| Spec `tokenUrl` unvalidated (credential exfiltration); cached token plain `str`; `*_FILE` perms unchecked | A02, A10 | High | 8.7 |
| No startup warnings for insecure combos; gated ops with no token fail only at call time; no strict mode | A05, A04 | Medium | 8.8 |
| No dependency-scan gate; `noqa` justifications unaudited; no `SECURITY.md` | A06 | Medium | 8.9 |
| No automated proof that secrets never reach logs/errors/resources/outputs; validation errors echo `input` values | A09 | High | 8.10 |

## 6. Accepted Risks

| Risk | Compensating control |
|---|---|
| File-based `MCP_SPEC_SOURCE` is operator-trusted input | Documented; no client-reachable path controls it; SHA-256 pin available |
| STDIO transport inherits the launching process's trust | Documented; no network listener is opened in STDIO mode |
| Inbound auth remains optional (`MCP_REQUIRE_INBOUND_AUTH=false`) for dev | Loud startup warning; `MCP_SECURITY_STRICT` fails boot in production |
| Undeclared upstream responses pass through unvalidated (Epic 6 behavior) | Documented; response bodies still byte-bounded |
| Heuristic ReDoS check cannot prove safety of every regex | Conservative: only flagged-construct rejection; documented limits |

## 7. OWASP Top 10 → Control Map

| OWASP 2021 | Controls delivered by EPIC-08 |
|---|---|
| A01 Broken Access Control | `MCP_REQUIRE_INBOUND_AUTH` + `MCP_INBOUND_TOKEN` (StaticTokenVerifier); `/metrics` gate; deny-by-default authz (existing) |
| A02 Cryptographic Failures | HTTPS-only spec fetch + `tokenUrl`; `SecretStr` end-to-end incl. cached OAuth2 tokens; `*_FILE` permission warning |
| A03 Injection | CR/LF rejection in header/cookie args; spec-`pattern` ReDoS vet; path quoting (existing) |
| A04 Insecure Design | This threat model; parser/model ceilings; strict mode; accepted-risk register |
| A05 Security Misconfiguration | Startup `insecure_config` warnings; `MCP_SECURITY_STRICT`; metrics gating |
| A06 Vulnerable Components | `pip-audit` in CI; ruff `S` rules with justified `noqa`; pin discipline |
| A07 AuthN Failures | Constant-time token compare; inbound bearer verification |
| A08 Integrity Failures | `MCP_SPEC_SHA256` pinning; spec validation before tool surface |
| A09 Logging/Monitoring | Structured `event` on every rejection; canary-secret redaction sweep |
| A10 SSRF | Egress policy on spec fetch (allowlist + post-DNS IP checks + redirect bound); upstream redirect credential stripping; `tokenUrl` validation |
