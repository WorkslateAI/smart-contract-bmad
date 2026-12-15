# Story 6.1 — Python project scaffold and engineering foundation

**Status:** Done ? mcp-server/pyproject.toml targets Python 3.12+ with pinned FastMCP/HTTPX/Pydantic/PyYAML/openapi-spec-validator; ruff, mypy, pytest configured and green locally and in the python-mcp CI job (104 tests pass). Verified 2026-12.

**Priority:** P0 — foundation for all other epic stories.

As a platform engineer,
I want a dedicated Python 3.12+ package with pinned dependencies, lint, type-check, and test tooling,
so that the MCP generation framework lands in a clean, independently buildable module that does not disturb the existing Java backend.

## Acceptance Criteria

- A new top-level module (for example `modules/mcp-server/`) contains a `pyproject.toml` targeting Python 3.12+ with pinned versions of FastMCP (current stable API), HTTPX, Pydantic, PyYAML, and an OpenAPI 3.x validation library.
- Lint and formatting (ruff), static type checking (mypy or pyright), and pytest with async support are configured and runnable through single documented commands.
- The package layout follows clean architecture with separated parsing, model generation, execution, transport, and configuration layers; no module reaches across layer boundaries without an interface.
- No Gradle, Java, Solidity, or existing REST API implementation files are modified; the module is self-contained.
- A module README documents setup, run, and test commands; no credentials, endpoints, or secrets are committed.
- The module is excluded from, or cleanly integrated into, existing CI without weakening current gates (Trivy, Gitleaks, npm audit thresholds unchanged).

## Open Decisions

- Decide the module location and name (`modules/mcp-server/` versus a top-level directory) and record it in the README.
- Decide the dependency/environment manager (uv, pip-tools, or Poetry) and document the choice.

## Dependencies

- None. This is the foundation for Stories 6.2–6.14.

## References

- Epic — [Dynamic MCP Server Generation from OpenAPI Specifications](../../epics/epic-06-MCPserver.md), Architecture Constraints, Technical Requirements 14
- Security guidance — [Security baseline](../../security.md), Secret handling and operations
