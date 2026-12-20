# Story 9.8 — Implement Health Checks and Service Recovery

**Story Points:** 3
**Status:** Done

As a platform engineer,
I want health checks and restart policies configured,
so that unhealthy services can be detected and recovered appropriately.

## Acceptance Criteria

- Health checks are defined for applicable services.
- Health checks validate service readiness.
- Compose dependencies use appropriate health conditions.
- Restart policies are configured.
- Startup order handles infrastructure dependencies.
- Logs are available through Docker Compose.
- Graceful shutdown is supported.

## Dependencies

- Stories 9.3 and 9.4 (Compose services and Camunda configuration in place).

## References

- Epic — [Containerize camunda 8.10.13 Using Docker and Docker Compose](../../epics/epic-09-Camunda-Containerize.md), STORY-08
