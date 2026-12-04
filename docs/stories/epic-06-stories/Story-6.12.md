# Story 6.12 — Docker deployment and CI integration

**Priority:** P1 — required to ship the service.

As a platform engineer,
I want the generated MCP server packaged in a hardened image wired into the deployment stack and CI,
so that it runs alongside the existing services with the same operational guarantees.

## Acceptance Criteria

- A multi-stage Dockerfile produces a minimal, non-root image running the streamable-HTTP server on a configurable port, consistent with the conventions in `deployment/Dockerfile` (non-root user, no unnecessary packages).
- A Docker Compose service joins `deployment/docker-compose.yaml` with externalized configuration for the spec source, upstream base URL, transport mode, port, and secret file mounts — following the existing `${VAR:default}` convention and loopback port binding.
- The service can target the compose `app` service or an external API without code changes.
- CI gains a Python job (lint, type-check, pytest) and an image build+Trivy scan for the MCP server; existing failure thresholds are unchanged and the Java/Node gates are untouched.
- Health and readiness endpoints exist for the HTTP mode so the compose healthcheck pattern can apply.
- No secrets are baked into the image or compose file; secret material comes from mounted files or environment variables only.
- Tests cover: image builds, container starts and serves the MCP tool surface over HTTP, and the compose service resolves its configured spec source.

## Open Decisions

- Decide whether the MCP server is a default compose service or behind a profile (for example `mcp`) like the existing `workflow` profile; record the choice.

## Dependencies

- Story 6.11 (HTTP transport for containerized serving); Story 6.8 (secret-mount conventions for credentials).

## References

- Epic — [Dynamic MCP Server Generation from OpenAPI Specifications](../../epics/epic-06-MCPserver.md), Technical Requirements 13–14
- Deployment conventions — [Dockerfile](../../../deployment/Dockerfile), [docker-compose.yaml](../../../deployment/docker-compose.yaml)
- Security guidance — [Security baseline](../../security.md), Verification and CI gates
