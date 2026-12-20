# Story 9.6 — Implement Environment Configuration

**Story Points:** 3
**Status:** Done

As a developer,
I want environment-specific configuration externalized,
so that the same Docker images can be used across development and testing environments.

## Acceptance Criteria

- Environment variables are used for configurable properties.
- A `.env.example` file is provided.
- Required environment variables are documented.
- Environment-specific configuration is separated.
- Secrets are not hardcoded.
- Sensitive files are excluded from Git.
- Missing required configuration fails safely.

## Dependencies

- Stories 9.2 and 9.3 (images and Compose configuration to externalize).

## References

- Epic — [Containerize camunda 8.10.13 Using Docker and Docker Compose](../../epics/epic-09-Camunda-Containerize.md), STORY-06
