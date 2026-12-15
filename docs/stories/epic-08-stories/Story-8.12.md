# Story 8.12 — End-to-end OWASP verification against the hostile corpus

**Status:** Done - implemented and verified 2026-12. Hostile corpus in tests/fixtures/security/ (7 fixtures + generator); tests/test_security_verification.py (19 tests) boots the server against every fixture: typed rejections for catastrophic regex, extreme constraints, nested towers; bounded graceful degradation for deep $ref chains and circular webs; hostile tokenUrl rejected before any token request; HTTP inbound-auth matrix (401 unauthenticated, real-client authenticated success, open health probes, gated metrics); oversized-stream abort and CRLF rejection against live servers; strict-mode boot matrix; redaction sweep integrated via tests/test_redaction_sweep.py. Verification report updated at docs/security/verification-report-epic-08.md. 19/19 green locally 2026-12-15.

**Story Points:** 5

As a security engineer,
I want a single verification pass that boots the server against the hostile-spec corpus and exercises every control from an external caller's perspective,
so that the epic's Definition of Done is demonstrated end to end rather than inferred from unit tests.

## Acceptance Criteria

- `tests/fixtures/security/` contains the hostile corpus: deep `$ref` chains, circular `$ref` webs, catastrophic `pattern` regexes, extreme constraint magnitudes, `http://` and private-IP spec URLs, spec with hostile OAuth2 `tokenUrl`, nested-object towers, and a valid baseline spec.
- Every hostile fixture produces a typed `SpecLoadError`/`ConfigurationError` rejection — never a crash, hang, or partial tool surface.
- End-to-end over HTTP transport: unauthenticated calls are rejected (8.6), valid-token calls succeed, `/metrics` obeys its gate, `/health/*` stays open.
- Upstream-facing verification: oversized streamed response aborts, redirect-to-private-IP fails, cross-origin redirect leaks no credentials, CRLF arguments rejected.
- Strict-mode boot fails on each documented insecure combination and boots clean on a hardened config.
- The redaction sweep (8.10) runs inside this suite so the verification covers every output surface in one run.
- A short verification report under `docs/` maps each OWASP category to the test that demonstrates the control.

## Dependencies

- Stories 8.2 through 8.11 — this story is the epic's exit gate.

## References

- Epic — [OWASP Security Hardening — Dynamic MCP Server](../../epics/epic-08-OWASP-Security.md), §4 Acceptance Criteria (all), §7 Definition of Done
