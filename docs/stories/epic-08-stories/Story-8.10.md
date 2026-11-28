# Story 8.10 — Secret and data-leakage redaction sweep

**Story Points:** 3

As a security engineer,
I want an automated sweep proving no credential, token, secret-file content, or internal address material reaches logs, error surfaces, MCP resources, or tool outputs,
so that information-disclosure regressions are caught by tests rather than by an incident.

## Acceptance Criteria

- A redaction-sweep test injects canary secrets (API keys, bearer tokens, `*_FILE` contents, confirmation token) and asserts none appear in: JSON log output, `ToolError`/`McpServerError` messages, `openapi://spec` and `openapi://tools` resources, or formatted tool results.
- `openapi://spec` sanitization additionally strips `externalDocs` URLs and contact/license URLs when `MCP_SANITIZE_EXTERNAL_URLS=true`; internal hostnames never reach clients in that mode.
- `logger.exception` paths are audited: the JSON formatter renders no frame locals — verified and documented.
- Pydantic validation errors returned to callers contain field names, locations, and error types only — never the submitted argument values.
- All authz denials, inbound-auth failures, and SSRF-policy rejections emit structured `event` fields for audit queries.
- The sweep runs against the hostile-fixture corpus so hostile specs cannot smuggle secrets into any surface either.

## Dependencies

- Stories 8.2, 8.5, 8.6, and 8.7 (the sweep exercises the surfaces those stories harden).

## References

- Epic — [OWASP Security Hardening — Dynamic MCP Server](../../epics/epic-08-OWASP-Security.md), §2.7 Logging, Errors, and Information Disclosure, AC-05, AC-07; A09 Logging & Monitoring Failures
