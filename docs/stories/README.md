# Stories

## Epic 0: Project Foundation & Engineering Setup

- [Story 0.1: Initialize Git Repository](epic-00-stories/Story-0.1.md)
- [Story 0.2: Establish BMAD Project Structure](epic-00-stories/Story-0.2.md)
- [Story 0.3: Create Gradle Java Project](epic-00-stories/Story-0.3.md)

## Epic 1: Enterprise API Security and Access Control

- [Story 1.1: Establish the transport security boundary](epic-01-stories/Story-1.1.md)
- [Story 1.2: Centralize request security and deny by default](epic-01-stories/Story-1.2.md)
- [Story 1.3: Authenticate callers and validate credentials](epic-01-stories/Story-1.3.md)
- [Story 1.4: Enforce role- and scope-based access](epic-01-stories/Story-1.4.md)
- [Story 1.5: Enforce asset and tenant entitlements](epic-01-stories/Story-1.5.md)
- [Story 1.6: Apply a restrictive Content Security Policy](epic-01-stories/Story-1.6.md)
- [Story 1.7: Standardize security failures and audit events](epic-01-stories/Story-1.7.md)
- [Story 1.8: Document security operations and verify controls](epic-01-stories/Story-1.8.md)
- [Story 1.9: Refactor sweep](epic-01-stories/Story-1.9.md)
- [Story 1.10: Verify the complete security request path](epic-01-stories/Story-1.10.md)

## Epic 2: Wallet-Based Token Movement

- [Story 2.1: Create transfer instruction API and database model](epic-02-stories/Story-2.1.md) — 5 points
- [Story 2.2: Validate wallet addresses and transfer eligibility](epic-02-stories/Story-2.2.md) — 3 points
- [Story 2.3: Create Camunda token movement BPMN workflow](epic-02-stories/Story-2.3.md) — 5 points
- [Story 2.4: Initiate KYC screening and correlate results](epic-02-stories/Story-2.4.md) — 3 points
- [Story 2.5: Initiate AML screening and correlate results](epic-02-stories/Story-2.5.md) — 3 points
- [Story 2.6: Initiate sanctions screening and correlate results](epic-02-stories/Story-2.6.md) — 3 points
- [Story 2.7: Implement authenticated screening-message ingestion](epic-02-stories/Story-2.7.md) — 5 points
- [Story 2.8: Aggregate compliance decisions and enforce timeouts](epic-02-stories/Story-2.8.md) — 5 points
- [Story 2.9: Implement pre-execution compliance and transfer validation](epic-02-stories/Story-2.9.md) — 3 points
- [Story 2.10: Implement Web3j blockchain adapter](epic-02-stories/Story-2.10.md) — 5 points
- [Story 2.11: Implement and test Solidity transfer restrictions](epic-02-stories/Story-2.11.md) — 3 points
- [Story 2.12: Track blockchain transaction status and finality](epic-02-stories/Story-2.12.md) — 5 points
- [Story 2.13: Implement reconciliation and final transfer status](epic-02-stories/Story-2.13.md) — 5 points
- [Story 2.14: Implement idempotency, retries, and recovery](epic-02-stories/Story-2.14.md) — 5 points
- [Story 2.15: Implement audit trail, monitoring, and alerts](epic-02-stories/Story-2.15.md) — 5 points
- [Story 2.16: Complete end-to-end transfer security testing](epic-02-stories/Story-2.16.md) — 5 points

## Epic 3: Standardized BPMN Design and Reusable Workflow Generator

- [Story 3.1: Build the BPMN standardization generator](epic-03-stories/Story-3.1.md)
- [Story 3.2: Generate reusable screening processes](epic-03-stories/Story-3.2.md)
- [Story 3.3: Invoke screening through Call Activities](epic-03-stories/Story-3.3.md)
- [Story 3.4: Standardize screening retries and failures](epic-03-stories/Story-3.4.md)
- [Story 3.5: Prevent unsafe payment resubmission](epic-03-stories/Story-3.5.md)
- [Story 3.6: Produce a machine-readable generation report](epic-03-stories/Story-3.6.md)
- [Story 3.7: Refactor sweep](epic-03-stories/Story-3.7.md)
- [Story 3.8: Verify generated workflows in Camunda](epic-03-stories/Story-3.8.md)

## Epic 4: Certificate Management and mTLS

- [Story 4.1: Create the PKI directory structure and OpenSSL configuration](epic-04-stories/Story-4.1.md)
- [Story 4.2: Generate the self-signed Root CA](epic-04-stories/Story-4.2.md)
- [Story 4.3: Generate and sign the server certificate](epic-04-stories/Story-4.3.md)
- [Story 4.4: Generate and sign the client certificate](epic-04-stories/Story-4.4.md)
- [Story 4.5: Create the PKCS12 keystores](epic-04-stories/Story-4.5.md)
- [Story 4.6: Create the Java truststores](epic-04-stories/Story-4.6.md)
- [Story 4.7: Validate certificates, keystores, and truststores](epic-04-stories/Story-4.7.md)
- [Story 4.8: Document Spring Boot mTLS configuration and handshake testing](epic-04-stories/Story-4.8.md)
- [Story 4.9: Refactor sweep](epic-04-stories/Story-4.9.md)
- [Story 4.10: Verify end-to-end mutual TLS between services](epic-04-stories/Story-4.10.md)

## Epic 5: Keycloak OIDC Authentication and Role-Based Access

- [Story 5.1: Externalize the Keycloak OIDC connection configuration](epic-05-stories/Story-5.1.md)
- [Story 5.2: Validate Keycloak-issued JWTs against the workslate realm](epic-05-stories/Story-5.2.md)
- [Story 5.3: Map Keycloak realm and client roles to Spring authorities](epic-05-stories/Story-5.3.md)
- [Story 5.4: Enforce role-based route policy, stateless sessions, and CORS](epic-05-stories/Story-5.4.md)
- [Story 5.5: Standardize authentication and authorization failure responses](epic-05-stories/Story-5.5.md)
- [Story 5.6: Cover the OIDC security path with integration tests](epic-05-stories/Story-5.6.md)
- [Story 5.7: Document the Keycloak integration and secured API usage](epic-05-stories/Story-5.7.md)
- [Story 5.8: Refactor sweep](epic-05-stories/Story-5.8.md)
- [Story 5.9: Verify end-to-end authentication and RBAC against a running Keycloak realm](epic-05-stories/Story-5.9.md)
- [Story 5.10: Implement consistent JWT signing and JWK-based signature validation](epic-05-stories/Story-5.10.md)

## Epic 6: Dynamic MCP Server Generation from OpenAPI Specifications

- [Story 6.1: Python project scaffold and engineering foundation](epic-06-stories/Story-6.1.md)
- [Story 6.2: OpenAPI specification ingestion and validation](epic-06-stories/Story-6.2.md)
- [Story 6.3: Operation and schema parsing with `$ref` resolution](epic-06-stories/Story-6.3.md)
- [Story 6.4: Dynamic Pydantic argument models for generated tools](epic-06-stories/Story-6.4.md)
- [Story 6.5: Dynamic FastMCP tool generation and registration](epic-06-stories/Story-6.5.md)
- [Story 6.6: Asynchronous HTTPX REST execution layer](epic-06-stories/Story-6.6.md)
- [Story 6.7: Authentication strategies for upstream REST calls](epic-06-stories/Story-6.7.md)
- [Story 6.8: Credential management and authorization for sensitive operations](epic-06-stories/Story-6.8.md)
- [Story 6.9: Standardized exception handling and observability](epic-06-stories/Story-6.9.md)
- [Story 6.10: MCP resources and prompts where applicable](epic-06-stories/Story-6.10.md)
- [Story 6.11: STDIO and streamable-HTTP transport modes](epic-06-stories/Story-6.11.md)
- [Story 6.12: Docker deployment and CI integration](epic-06-stories/Story-6.12.md)
- [Story 6.13: Refactor sweep](epic-06-stories/Story-6.13.md)
- [Story 6.14: End-to-end verification against a live REST API](epic-06-stories/Story-6.14.md)

## Epic 7: Kafka Integration – Reliable Contract Message Consumption

- [Story 7.1: Externalize Kafka configuration and provision topics](epic-07-stories/Story-7.1.md) — 3 points
- [Story 7.2: Contract initialization message model and serialization](epic-07-stories/Story-7.2.md) — 3 points
- [Story 7.3: Configure the shared KafkaTemplate producer](epic-07-stories/Story-7.3.md) — 3 points
- [Story 7.4: Contract initialization consumer with manual acknowledgment](epic-07-stories/Story-7.4.md) — 5 points
- [Story 7.5: Database-backed inbox idempotency](epic-07-stories/Story-7.5.md) — 5 points
- [Story 7.6: Transactional contract processing flow](epic-07-stories/Story-7.6.md) — 5 points
- [Story 7.7: Exponential retry and exception classification](epic-07-stories/Story-7.7.md) — 3 points
- [Story 7.8: Dead letter topic publishing and recovery](epic-07-stories/Story-7.8.md) — 3 points
- [Story 7.9: Structured logging and messaging metrics](epic-07-stories/Story-7.9.md) — 3 points
- [Story 7.10: Testcontainers integration suite for delivery guarantees](epic-07-stories/Story-7.10.md) — 5 points
- [Story 7.11: Refactor sweep](epic-07-stories/Story-7.11.md) — 2 points
- [Story 7.12: End-to-end fault-tolerance verification](epic-07-stories/Story-7.12.md) — 5 points

## Epic 8: OWASP Security Hardening for the Generated MCP Server

- [Story 8.1: Threat model and OWASP control baseline](epic-08-stories/Story-8.1.md) — 2 points
- [Story 8.2: Harden remote spec fetch against SSRF](epic-08-stories/Story-8.2.md) — 5 points
- [Story 8.3: Bound spec parsing and $ref resolution](epic-08-stories/Story-8.3.md) — 3 points
- [Story 8.4: Constrain dynamic model generation](epic-08-stories/Story-8.4.md) — 3 points
- [Story 8.5: Bound upstream responses and redirect credential safety](epic-08-stories/Story-8.5.md) — 5 points
- [Story 8.6: Inbound authentication for streamable-HTTP transport](epic-08-stories/Story-8.6.md) — 5 points
- [Story 8.7: Harden credential handling and OAuth2 token endpoint validation](epic-08-stories/Story-8.7.md) — 3 points
- [Story 8.8: Secure configuration warnings and strict mode](epic-08-stories/Story-8.8.md) — 3 points
- [Story 8.9: Dependency and static security gates](epic-08-stories/Story-8.9.md) — 2 points
- [Story 8.10: Secret and data-leakage redaction sweep](epic-08-stories/Story-8.10.md) — 3 points
- [Story 8.11: Refactor sweep](epic-08-stories/Story-8.11.md) — 2 points
- [Story 8.12: End-to-end OWASP verification against the hostile corpus](epic-08-stories/Story-8.12.md) — 5 points

## Epic 9: Containerize Camunda 8.9.18 Using Docker and Docker Compose

- [Story 9.1: Analyze existing Camunda deployment](epic-09-stories/Story-9.1.md) — 3 points
- [Story 9.2: Create or update Dockerfiles](epic-09-stories/Story-9.2.md) — 5 points
- [Story 9.3: Implement Docker Compose orchestration](epic-09-stories/Story-9.3.md) — 5 points
- [Story 9.4: Configure Camunda 8.9.18 services](epic-09-stories/Story-9.4.md) — 5 points
- [Story 9.5: Implement container networking and persistence](epic-09-stories/Story-9.5.md) — 3 points
- [Story 9.6: Implement environment configuration](epic-09-stories/Story-9.6.md) — 3 points
- [Story 9.7: Implement container security hardening](epic-09-stories/Story-9.7.md) — 3 points
- [Story 9.8: Implement health checks and service recovery](epic-09-stories/Story-9.8.md) — 3 points
- [Story 9.9: Implement deployment validation and testing](epic-09-stories/Story-9.9.md) — 5 points
- [Story 9.10: Document Docker deployment and operations](epic-09-stories/Story-9.10.md) — 2 points

See the [epic index](../epics/README.md) and the
[requirement-to-code traceability guide](../traceability.md) for the path from
requirements and acceptance criteria to design, source, and tests.
