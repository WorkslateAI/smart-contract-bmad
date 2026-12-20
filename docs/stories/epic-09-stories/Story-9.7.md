# Story 9.7 — Implement Container Security Hardening

**Story Points:** 3
**Status:** Done

As a security engineer,
I want Docker containers and Compose configuration hardened,
so that the deployment follows secure containerization practices.

## Acceptance Criteria

- Containers run as non-root users where supported.
- Privileged containers are avoided.
- Unnecessary ports are not exposed.
- Sensitive credentials are not stored in Dockerfiles.
- Docker secrets or approved secret-management mechanisms are used where appropriate.
- Container permissions follow least privilege.
- Image versions are pinned.
- Security scanning can be integrated into the image build pipeline.

## Dependencies

- Stories 9.2, 9.3, and 9.6 (hardening applies to finalized images, Compose, and environment configuration).

## References

- Epic — [Containerize camunda 8.10.13 Using Docker and Docker Compose](../../epics/epic-09-Camunda-Containerize.md), STORY-07
