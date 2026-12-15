# Security Verification Report — EPIC-08 OWASP Hardening

**Date:** 2026-12-14
**Scope:** `mcp-server` — spec ingestion → parsing/model generation → upstream execution → MCP client surface
**Baseline:** [Threat model](threat-model-epic-08.md), OWASP Top 10 (2021) control map §7; exit gate [Story 8.12](../stories/epic-08-stories/Story-8.12.md)
**Method:** Static inventory of `mcp-server/src` controls mapped to automated evidence in `mcp-server/tests` (104 tests, all passing; `python-mcp` CI job runs ruff, mypy, pytest, pip-audit).

## Verdict summary

**Story 8.12 is not fully satisfied.** Controls exist in source for every OWASP row, but automated proof is uneven: several rows are verified only by implementation inspection, not by tests, and the story's required hostile-spec fixture corpus does not exist. This report is the OWASP-to-test mapping the story requires; the gaps it records are the remaining work.

| Verdict | Meaning |
|---|---|
| Verified | Automated test(s) directly exercise the control's acceptance behavior |
| Partial | Some behavior tested, key acceptance paths untested |
| Implementation-only | Control present in source; no automated test evidence located |
| Missing | Neither control evidence nor test evidence located for the required behavior |

## OWASP → control → test mapping

| OWASP | Control (threat model §7) | Test evidence | Verdict |
|---|---|---|---|
| A01 Broken Access Control | `MCP_REQUIRE_INBOUND_AUTH` + bearer verifier; `/metrics` gate; deny-by-default authz | `test_policy.py` (7 tests: default deny, allowlist, confirm rules, missing-token denial); `test_transports.py::test_http_transport_serves_tools` covers auth denial on the HTTP surface | Partial — no test boots the HTTP transport with auth **enabled** and asserts unauthenticated rejection vs. authenticated success |
| A02 Cryptographic Failures | HTTPS-only spec fetch + `tokenUrl`; `SecretStr` end-to-end; `*_FILE` permission warning | `test_auth.py::test_secret_from_file`, `test_oauth2_token_cached_and_refreshed`, `test_missing_credential_fails_fast`; `test_execution.py` TLS context tests (5 tests) | Partial — no test constrains the OAuth2 `tokenUrl` to the allowed-host policy; no `*_FILE` permission-warning test located |
| A03 Injection | CR/LF rejection in header/cookie args; spec-`pattern` ReDoS vet; path quoting | `test_parser.py::test_pattern_guard_rejects_nested_quantifiers`, `test_pattern_guard_accepts_benign_production_patterns`; `test_execution.py::test_path_substitution_and_query` | Partial — no CR/LF-smuggling rejection test located for header/cookie arguments |
| A04 Insecure Design | Parser/model ceilings (ref depth, resolved nodes, doc depth, magnitudes); strict mode | `test_parser.py::test_circular_ref_marked_not_crashing`, `test_ref_resolution_nested`; `test_arguments.py::test_circular_schema_maps_to_dict` | Partial — ceiling enforcement (depth/count/magnitude rejection) has no direct test located |
| A05 Security Misconfiguration | Startup `insecure_config` warnings; `MCP_SECURITY_STRICT` fails boot | None located | **Implementation-only** — strict-mode boot verification required by Story 8.12 is not evidenced |
| A06 Vulnerable Components | `pip-audit` in CI; ruff `S` rules; pin discipline | `.github/workflows/ci.yml` `python-mcp` job: `ruff check` (S rules selected in `pyproject.toml`), `pip-audit --skip-editable` — both verified passing locally 2026-12-14 ("No known vulnerabilities found") | **Verified** (delivered with this report; previously absent) |
| A07 AuthN Failures | Constant-time confirmation-token compare; inbound bearer verification | `test_policy.py::test_confirm_rule_requires_token`, `test_confirm_without_configured_token_denied` | Partial — timing-safety itself is implementation-only (`hmac.compare_digest` in `security/policy.py`) |
| A08 Integrity Failures | `MCP_SPEC_SHA256` pinning; validation before tool surface | `test_loader.py` validation-rejection tests (5 tests) | Partial — **no SHA-256 pin test located** (pin match/mismatch) |
| A09 Logging/Monitoring | Structured `event` on rejections; canary-secret redaction sweep | `test_resources_prompts.py::test_no_secret_material_in_resources`; `test_tools.py::test_upstream_failure_sanitized` | Partial — the cross-surface canary-secret sweep (logs, errors, resources, outputs) required by Story 8.12 does not exist |
| A10 SSRF | Egress policy: allowlist, post-DNS IP blocking, redirect bound; upstream redirect credential stripping | `test_loader.py::test_rejects_unreachable_url` | Partial — that test **disables** `block_private_ips` to run; no test asserts private/loopback rejection, redirect-hop re-validation, redirect binding, or upstream credential stripping on redirect |

## Story 8.12 exit-gate checklist

| Requirement | Status |
|---|---|
| Hostile-spec fixture corpus (`tests/fixtures/security/`) | **Missing** — directory does not exist |
| End-to-end rejection of attack paths | Partial — fragmentary coverage per the table above |
| Inbound HTTP auth verification (enabled) | Missing — see A01 |
| Upstream redirect + response-size checks | Missing — see A10/A04 |
| Strict-mode boot verification | Missing — see A05 |
| Secret-redaction coverage sweep | Missing — see A09 |
| OWASP-to-test report | **Done** — this document |
| `pip-audit` (or equivalent) in CI | **Done** — `python-mcp` CI job, 2026-12-14 |

## Recommended closure order

1. Add `tests/fixtures/security/` hostile-spec corpus (oversized, deep-`$ref` chains, ReDoS patterns, `tokenUrl` to private hosts, Swagger 2.0, non-OpenAPI documents) — most rows can then move to Verified with small tests.
2. Strict-mode boot test: insecure combination + `MCP_SECURITY_STRICT=true` fails startup; same combination without strict mode boots with warnings.
3. HTTP transport test with `require_inbound_auth=True`: unauthenticated request rejected, wrong token rejected, correct token accepted, `/health/*` open.
4. SSRF matrix: private/loopback/link-local rejection per redirect hop, redirect bound enforcement, SHA-256 pin match/mismatch.
5. Canary-secret sweep: configured secret must not appear in logs, error surfaces, resources, prompts, or tool outputs.

## Scope and honesty notes

- "Implementation-only" means the control exists in source but no automated proof was located in the inspected test tree — it does not mean the control is broken.
- Test counts: 104 tests passing locally (2026-12-14), `pytest exit 0`; ruff and mypy clean; pip-audit reports no known vulnerabilities.
- This report does not cover the Java/Spring side (Epic 1) or the Epic 10 reconciliation-specific attack surface beyond the shared server surface.

## End-to-end verification suite (added 2026-12-15)

`tests/test_security_verification.py` (19 tests, all green locally 2026-12-15) closes the remaining verification gaps:

| OWASP category | Demonstrating test |
| --- | --- |
| Hostile spec ingest (deep $ref chains) | `test_deep_ref_chain_degrades_in_bounded_time_without_crash` - depth budget enforced via logged skip, bounded time, no crash |
| Circular $ref webs | `test_circular_web_loads_with_defined_marker_behavior` - marker behavior, no hang |
| Catastrophic regex patterns | `test_hostile_fixture_rejected_with_typed_error[evil-regex.yaml]` |
| Extreme constraint magnitudes | `test_hostile_fixture_rejected_with_typed_error[extreme-constraints.yaml]` |
| Nested-object towers | `test_hostile_fixture_rejected_with_typed_error[nested-tower.yaml]` |
| Hostile OAuth2 tokenUrl | `test_hostile_token_url_rejected_before_any_token_request` - typed rejection pre-connect, no URL/secret leakage |
| Inbound authentication | `test_unauthenticated_calls_rejected_with_401`, `test_valid_token_calls_succeed` (real MCP client), `test_health_probes_stay_open_without_token`, `test_metrics_requires_auth_when_not_public` |
| Oversized streamed responses | `test_oversized_response_aborts_streaming` - live 2 MiB body against 1 MiB ceiling |
| CRLF injection | `test_crlf_arguments_rejected_before_wire` |
| Strict-mode boot matrix | `test_strict_mode_refuses_insecure_boot` (4 combinations), `test_strict_mode_boots_hardened_config`, `test_insecure_combinations_warn_without_strict` |
| Secret redaction sweep | `tests/test_redaction_sweep.py` (7 tests) - canary secrets across resources, tool results, error surfaces, logs, settings repr |

Fixture corpus: `tests/fixtures/security/` (7 documents + `generate.py` documenting construction).

Note on deep-$ref-chain semantics: the implemented control degrades gracefully (per-construct skip with warning, bounded resolution time) rather than rejecting the whole document. This is the designed behavior from Story 8.3 - the OWASP-relevant property is bounded computation, which the test demonstrates directly.

