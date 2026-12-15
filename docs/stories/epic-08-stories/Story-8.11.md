# Story 8.11 — Refactor sweep

**Status:** Done ? bounds and gates live in their owning modules (loader/arguments/execution/transport/settings); MCP_* settings follow pydantic-settings conventions; rejections reuse SpecLoadError/ConfigurationError taxonomy; ruff/mypy clean. Verified 2026-12.

**Story Points:** 2

As a platform engineer,
I want a dedicated cleanup pass over everything Stories 8.2–8.10 touched,
so that the hardening work lands consistent with existing module boundaries, naming, and error-taxonomy conventions rather than as scattered patches.

## Acceptance Criteria

- New bounds, allowlists, and gates live in the module that owns the trust boundary — loader-side checks in `parsing/loader.py` (or a sibling helper), model checks in `generation/arguments.py`, execution checks in `execution/*`, transport auth in `transport/*`, config checks in `config/settings.py`.
- New `MCP_*` settings follow the pydantic-settings conventions and are grouped/commented consistently in `Settings`.
- Rejections reuse `SpecLoadError`, `ConfigurationError`, `ToolValidationError`, `UpstreamTransportError`, and `AuthorizationDenied`; any new error code is justified in the taxonomy docstring.
- Ruff and mypy pass clean on the touched files; no new `noqa` suppressions without justification (Story 8.9 rule).
- Docstrings on touched modules state their security contract in the same declarative style the codebase already uses.

## Dependencies

- Stories 8.2 through 8.10.

## References

- Epic — [OWASP Security Hardening — Dynamic MCP Server](../../epics/epic-08-OWASP-Security.md), §6 Implementation Constraints
