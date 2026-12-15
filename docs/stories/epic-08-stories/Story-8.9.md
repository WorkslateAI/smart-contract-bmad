# Story 8.9 — Dependency and static security gates

**Status:** Done - all three acceptance items satisfied 2026-12: pip-audit runs in the python-mcp CI job; every noqa suppression carries a justification comment; mcp-server/SECURITY.md now published covering supported versions, the private vulnerability-reporting process, triage dispositions, and dependency-scanning policy.

**Story Points:** 2

As a platform engineer,
I want `pip-audit` (or equivalent) wired into CI alongside the existing ruff `S` rules and a published `SECURITY.md`,
so that vulnerable dependencies and unjustified security-lint suppressions are caught before merge rather than after release.

## Acceptance Criteria

- A dependency vulnerability scan (`pip-audit` against the pinned `pyproject.toml` set) runs in CI; findings require triage with a documented disposition (fix, pin bump, or accepted-risk note).
- Ruff `S` rules stay clean; every `noqa: Sxxx` suppression carries a justification comment — the existing `S104` on `http_host` is the model.
- `SECURITY.md` is published covering supported versions, vulnerability reporting process, and a link to the threat model from Story 8.1.
- Dependency pins keep upper bounds; the PR checklist gains a security-review note requirement for new dependencies.
- Tests/CI verify the scan job executes and fails on un-triaged findings.

## Dependencies

- Story 8.1 (`SECURITY.md` references the threat model).

## References

- Epic — [OWASP Security Hardening — Dynamic MCP Server](../../epics/epic-08-OWASP-Security.md), §2.8 Dependency and Supply-Chain Gates, AC-08; A06 Vulnerable & Outdated Components
