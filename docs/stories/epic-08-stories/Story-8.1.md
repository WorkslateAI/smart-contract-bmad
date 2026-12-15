# Story 8.1 — Threat model and OWASP control baseline

**Status:** Done ? docs/security/threat-model-epic-08.md published covering all three adversary classes, four trust boundaries, the confirmed-controls inventory, gap register, and accepted risks. Verified 2026-12.

**Story Points:** 2

As a security engineer,
I want a written threat model mapping the MCP server's trust boundaries and existing controls to the OWASP Top 10,
so that every subsequent hardening story traces to a named risk and no gap is fixed without evidence.

## Acceptance Criteria

- A threat model document is published under `docs/` covering the three adversary classes (malicious spec author, untrusted MCP client, hostile upstream API) and the four trust boundaries (spec ingestion, parser/model generation, upstream execution, MCP client surface).
- Every control already present in the code — `yaml.safe_load`, the 10 MiB spec cap, local-only `$ref`, `SecretStr` credential handling, deny-by-default authz policy, constant-time confirmation token, sanitized error taxonomy, bounded log fields — is recorded as a confirmed control with a code reference.
- Every gap feeding Stories 8.2–8.10 is recorded with an OWASP category, a severity, and the story that closes it.
- Accepted risks (e.g. file-based spec sources are operator-trusted) are listed with their compensating controls.

## Dependencies

- None — this story seeds the rest of the epic.

## References

- Epic — [OWASP Security Hardening — Dynamic MCP Server](../../epics/epic-08-OWASP-Security.md), §1.2 Attacker Model, §3 OWASP Top 10 Mapping
