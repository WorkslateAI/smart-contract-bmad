Story 0.5 — Configure Application Profiles

**Status:** Done ? application.yaml plus application-local/test/prod.yaml profiles exist in modules/contracts/src/main/resources; production secrets are externalized via compose env vars. Verified 2026-12.

As a developer,
I want separate application configurations for environments,
so that development, test, and production settings are isolated.

Profiles
application.yml
application-local.yml
application-test.yml
application-prod.yml
Acceptance Criteria
Local profile works
Test profile works
Production configuration contains no secrets
Environment variables override defaults
Sensitive configuration is externalized