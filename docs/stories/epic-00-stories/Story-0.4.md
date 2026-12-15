Story 0.4 — Bootstrap Spring Boot Application

**Status:** Done ? GeneralContractApplication exists; the app container is healthcheck-gated in deployment/docker-compose.yaml and its readiness is verified by tests/e2e-smoke.sh. Verified 2026-12.

As a developer,
I want a running Spring Boot application,
so that subsequent services can be implemented on a stable application foundation.

Acceptance Criteria
Application starts successfully
/actuator/health returns UP
Application supports environment-specific configuration
Application shuts down gracefully
Basic logging is configured
Initial package structure

ai.generalcontracts.startup

├── api
├── config
├── config/security
├── application
├── domain
├── model
├── repository
├── service
├── worker
├── util
└── boot