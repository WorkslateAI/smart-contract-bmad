# Story 11.2 — Java Worker Application Scaffolding and Externalized Configuration

**Story Points:** 5
**Status:** Ready

As a reconciliation platform engineer,
I want a dedicated Java 25 / Spring Boot worker application with a reusable job-handling pattern and fully externalized configuration,
so that every subsequent worker implementation plugs into a consistent, configurable foundation instead of duplicating boilerplate.

## Acceptance Criteria

- A Java 25 / Spring Boot application is created with Gradle build, structured per the epic package layout: `com.workslate.reconciliation` with `configuration`, `workers`, `mcp`, `ai`, `kafka`, `model`, `service`, and `exception` packages.
- Zeebe Java job-worker integration is configured and the application connects to the Camunda 8.10 cluster using externalized connection settings.
- A reusable worker implementation pattern is established — no duplicated job-handling logic across workers — providing centralized job completion, job failure, retry handling, exception mapping, structured logging, and correlation ID propagation.
- Centralized typed process-variable models are implemented per the Story 11.1 schema (`ReconciliationContext`, `Transaction`, `ReconciliationResult`, `DisputeEvent`, `ApprovalDecision`).
- Environment-driven configuration is provided through `application.yml` covering Camunda (cluster connection, gateway address, authentication, tenant, worker execution settings, job timeout, retry configuration), MCP (endpoint URL, connection/request timeouts, tool discovery and invocation settings), AWS Bedrock (region, model ID, credentials provider, timeouts, inference configuration), and Kafka (bootstrap servers, producer configuration, dispute topic, serialization, delivery guarantees, idempotency).
- Profile-specific configuration files exist: `application-local.yml`, `application-dev.yml`, `application-prod.yml`, plus a `.env.example` documenting every required environment variable.
- No credentials, tokens, endpoints, or environment-specific secrets are hardcoded in Java classes.
- Worker exception types (`WorkerException`, `McpInvocationException`, `ReconciliationException`) are defined with documented mapping to job failure vs. BPMN error semantics.
- Unit tests cover the reusable worker pattern (completion, failure, retry, exception mapping); a smoke test demonstrates the application booting and subscribing to a test job type.

## Dependencies

- Story 11.1 — architecture blueprint, worker-type catalog, and variable schema.

## References

- Epic — [Implement and Deploy AI-Powered Financial Reconciliation Workflow](../../epics/epic-11-workflow.md), Sections 4 (Java Worker Implementation Architecture), 5 (Configuration Requirements), and 7 (Process Variables)
