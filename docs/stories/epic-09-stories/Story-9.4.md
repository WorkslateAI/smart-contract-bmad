# Story 9.4 — Configure Camunda 8.10.13 Services

**Story Points:** 5
**Status:** Done

As an application developer,
I want Camunda 8.10.13 components configured correctly within Docker,
so that existing workflows and application integrations continue to operate.

## Acceptance Criteria

- Required Camunda 8.10.13 components are configured.
- Component versions are compatible.
- Zeebe connectivity is configured correctly.
- Operate and Tasklist connectivity is validated where applicable.
- Identity and authentication configuration is preserved.
- Connectors and workers are configured where required.
- Existing workflow deployment and execution are validated.
- No unnecessary Camunda components are introduced.

## Dependencies

- Story 9.3 (Compose orchestration in place).

## References

- Epic — [Containerize Camunda 8.10.13 Using Docker and Docker Compose](../../epics/epic-09-Camunda-Containerize.md), STORY-04
