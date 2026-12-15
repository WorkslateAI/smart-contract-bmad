# Story 6.8 — Credential management and authorization for sensitive operations

**Status:** Done ? security/policy.py implements deny-by-default authorization with first-match rules and constant-time token comparison; credentials resolve from env/*_FILE as SecretStr; test_policy.py (7 tests) plus confirmation-gating tests in test_tools.py. Verified 2026-12.

**Priority:** P1 — hard requirement in the epic's architecture constraints.

As a security engineer,
I want credentials sourced exclusively from external secret-backed configuration and sensitive operations gated by explicit authorization policy,
so that generated tools can never leak secrets or execute irreversible operations without confirmation.

## Acceptance Criteria

- All credentials (API keys, OAuth2 client secrets, tokens) resolve at runtime from environment variables or mounted secret files; names and locations are externalized — nothing sensitive is committed or logged.
- Credential material never appears in logs, error messages, tool descriptions, or MCP responses; the failure surfaces are generic.
- A declarative authorization policy classifies operations (default-deny for writes, or an explicit allowlist/denylist keyed on tags, methods, or path patterns) so read operations remain usable while writes require policy approval.
- Operations marked irreversible or financial (for example transfers or payments) require an explicit confirmation/authorization token or step-up grant per call; no such operation executes automatically — satisfying the epic constraint verbatim.
- Authorization decisions are logged as allow/deny events with a correlation identifier, consistent with the security baseline — no principal identifiers, token contents, or request bodies in the log.
- Tests cover: secret resolution from the configured source, credential absence in all log and error surfaces, policy gating of a write operation, denial of an irreversible operation lacking confirmation, and successful execution with valid authorization.

## Dependencies

- Story 6.7 (authentication strategies exist for the credentials being managed); Story 6.5 (tools to gate).

## References

- Epic — [Dynamic MCP Server Generation from OpenAPI Specifications](../../epics/epic-06-MCPserver.md), Technical Requirement 9, Architecture Constraints (explicit authorization, irreversible financial operations)
- Security guidance — [Security baseline](../../security.md), Secret handling and operations
