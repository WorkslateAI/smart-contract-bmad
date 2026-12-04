# Chain Settlement Platform
[![Watch a one-minute video tour of smart-contract-bmad](https://gitdiagram.com/video-badge.svg)](https://gitdiagram.com/git-karandeep/smart-contract-bmad/video)


> Blockchain-backed smart-contract orchestration using **Spring Boot 4, Camunda 8 (Zeebe), Kafka, Solidity and Web3j**, documented in **BMAD** style (Brief → PRD → Architecture → Stories → Dev/QA).

| | |
|---|---|
| **Status** | Draft v0.1 |
| **Method** | BMAD (Breakthrough Method for Agile AI-Driven Development) |
| **Domain (reference)** | Tokenized asset transfer with escrowed settlement |
| **Runtime** | java 25, spring boot 4.x |

![Animated BMAD workflow from project brief through API spec, PRD, architecture, and implementation, with the settlement flow and collaborating agents](docs/assets/bmad-enterprise-blockchain-flow.gif)

## Documentation map

- [Project brief](docs/brief/index.md)
- [PRD](docs/prd/index.md)
- [Architecture index](docs/architecture/index.md)
- [Architecture overview](docs/architecture.md)
- [API spec](docs/api-spec.md)
- [Security](docs/security.md)
- [Dependency management (Renovate)](docs/dependency-management.md)
- [Epics](docs/epics/README.md)
- [Stories](docs/stories/README.md)
- [Architecture decisions](docs/decisions/README.md)
- [Requirement-to-code traceability](docs/traceability.md)

---

## Table of Contents

1. [Project Brief](#1-project-brief)
2. [Assumptions](#2-assumptions)
3. [Requirements (PRD summary)](#3-requirements-prd-summary)
4. [End-to-End Flow](#4-end-to-end-flow)
5. [Technology Stack](#5-technology-stack)
6. [Architecture](#6-architecture)
7. [Smart Contracts](#7-smart-contract)
8. [BPMN Process & Workers](#8-bpmn-process--workers)
9. [Kafka Topics & Contracts](#9-kafka-topics--contracts)
10. [Project Structure](#10-project-structure)
11. [Getting Started](#11-getting-started)
12. [Testing Strategy](#12-testing-strategy)
13. [Security & Operations](#13-security--operations)
14. [BMAD Workflow, Agents & Backlog](#14-bmad-workflow-agents--backlog)
15. [Definition of Done](#15-definition-of-done)

---

## 1. Project Brief

**Problem.** Parties need a shared, tamper-evident record of ownership and settlement, but business processes (validation, approvals, retries, exceptions, human tasks) are long-running and cannot live inside a smart contract.

**Solution.** Split responsibilities cleanly:

| Concern | Owner |
|---|---|
| Ownership, settlement finality, invariants | **Solidity contracts** (source of truth) |
| Long-running orchestration, timers, human tasks, compensation | **Camunda 8 (Zeebe)** |
| Asynchronous integration & event distribution | **Kafka** |
| Chain I/O (sign, submit, listen, decode) | **Web3j** behind a `chain-adapter` port |
| Domain data, projections, outbox, audit | **MongoDB** |
| APIs, security, glue | **Spring Boot** |

**Success criteria**

- A settlement is never executed twice (idempotent end-to-end).
- Any process instance can be explained from chain tx hash → Kafka event → BPMN history.
- MongoDB projection can be fully rebuilt from chain events.
- Chain outage or reorg never leaves a process in an unrecoverable state.

---

## 2. Assumptions

| # | Assumption | If it changes |
|---|---|---|
| A1 | EVM-compatible chain (Ethereum L2 / Polygon / Besu private network), Solidity contracts, Web3j client | Hyperledger Fabric: swap `chain-adapter` implementation, keep the port interface |
| A2 | Camunda 8 (Zeebe) with external job workers | Camunda 7: use embedded engine and Java delegates; MongoDB still holds domain data only |
| A3 | Camunda keeps its own process-state store (Zeebe + Elasticsearch/OpenSearch). MongoDB is **not** the engine's persistence layer | n/a (Camunda does not support MongoDB as engine DB) |
| A4 | Chain is the source of truth for ownership/settlement; MongoDB is a projection plus workflow data | If chain is only an audit log, relax the reconciliation rules in 6.4 |
| A5 | java 25, spring boot 4.x | Quarkus / Micronaut: adjust modules only |

---

## 3. Requirements (PRD summary)

### Functional

| ID | Requirement |
|---|---|
| FR-1 | Create a transfer request via REST; returns a `businessId` immediately (202). |
| FR-2 | Validate request (schema, entitlement, compliance check) before any chain interaction. |
| FR-3 | Fund escrow and execute settlement on-chain via contract calls. |
| FR-4 | Wait for N block confirmations before marking settlement final. |
| FR-5 | Handle revert, timeout, and reorg with defined compensation paths. |
| FR-6 | Manual approval step for transfers above a configurable threshold (Camunda user task). |
| FR-7 | Publish domain events to Kafka on each state transition. |
| FR-8 | Query transfer status and full audit trail. |
| FR-9 | Rebuild projections from chain history on demand. |

### Non-Functional

| ID | Requirement |
|---|---|
| NFR-1 | At-least-once delivery everywhere; exactly-once **effect** via idempotency keys. |
| NFR-2 | Private keys never in app config or logs; signing via KMS/HSM or Vault. |
| NFR-3 | p95 API response < 300 ms (async acceptance, not settlement). |
| NFR-4 | Horizontal scaling of workers and consumers without duplicate chain submissions. |
| NFR-5 | Full traceability: `businessId` and `txHash` in every log line and event. |

---

## 4. End-to-End Flow

### 4.1 Happy path

```mermaid
sequenceDiagram
    autonumber
    actor Client
    participant API as api-service
    participant Mongo as MongoDB
    participant Z as Camunda 8 (Zeebe)
    participant W as workflow-workers
    participant CA as chain-adapter (Web3j)
    participant SC as Smart Contracts
    participant K as Kafka
    participant L as chain-listener

    Client->>API: POST /transfers
    API->>Mongo: save Transfer(PENDING) + outbox
    API->>Z: start process (businessId)
    API-->>Client: 202 Accepted {businessId}

    Z->>W: job: validate-transfer
    W->>Mongo: load + validate
    Z->>W: job: submit-escrow-tx
    W->>CA: fundEscrow(businessId, ...)
    CA->>SC: tx (signed)
    CA-->>W: txHash
    W->>Mongo: Transfer(SUBMITTED, txHash)
    W->>K: chain.tx.submitted

    Note over Z: Intermediate message catch event<br/>"TxConfirmed" (correlation = businessId)<br/>+ timer boundary event

    SC-->>L: event EscrowFunded / SettlementExecuted
    L->>L: wait N confirmations, check reorg
    L->>K: chain.tx.confirmed
    K->>W: consume
    W->>Z: publish message TxConfirmed (messageId = txHash:logIndex)

    Z->>W: job: finalize-transfer
    W->>Mongo: Transfer(SETTLED) + outbox
    W->>K: settlement.events (SettlementCompleted)
```

### 4.2 Exception paths

| Situation | Detection | Handling |
|---|---|---|
| Validation fails | Worker throws BPMN error `VALIDATION_FAILED` | Error end event → `REJECTED`, event published |
| Approval needed | DMN / gateway on amount | User task; timer escalation after SLA |
| Tx reverted | Receipt `status=0` or `chain.tx.failed` | Compensation subprocess: release escrow if funded, mark `FAILED` |
| No confirmation in time | Timer boundary event | Reconciliation subprocess (see 6.4) |
| Reorg drops tx | Listener sees removed log / depth regress | Emit `chain.tx.reorged`; process rewinds to `SUBMITTED` and resubmits |
| Duplicate request | Unique `businessId` in Mongo and in contract | Return existing transfer; contract reverts with `AlreadyProcessed` |
| Worker crash after submit, before persist | Nonce + `businessId` lookup on chain | On retry, adapter queries chain first → reuses existing tx |

### 4.3 Status model

```
PENDING → VALIDATED → [AWAITING_APPROVAL] → SUBMITTED → CONFIRMING → SETTLED
                  ↘ REJECTED          ↘ FAILED / CANCELLED / RECONCILING
```

---

## 5. Technology Stack

| Layer | Technology | Notes |
|---|---|---|
| Language / Runtime | java 25, spring boot 4.x | Virtual threads enabled for I/O-heavy workers |
| Orchestration | Camunda 8 (Zeebe), Spring Zeebe SDK (`@JobWorker`) | BPMN 2.0 + DMN; Operate/Tasklist for ops |
| Messaging | Apache Kafka, Spring Kafka | Idempotent producer, DLT per topic |
| Blockchain client | Web3j 4.x | Generated Java wrappers from ABI/BIN |
| Smart contracts | Solidity ^0.8.x, OpenZeppelin | Foundry (tests/fuzz) or Hardhat |
| Persistence | MongoDB (domain, projections, outbox) | Camunda has its own store (A3) |
| Process search store | Elasticsearch / OpenSearch | Required by Camunda 8 |
| Build | gradle (multi-module) | `web3j-maven-plugin` for wrapper generation |
| Security | Spring Security (OAuth2/JWT), Vault/KMS | Signing abstraction |
| Observability | Micrometer, OpenTelemetry, Prometheus, Grafana | Trace id = `businessId` baggage |
| Testing | JUnit 5, Testcontainers, Camunda Process Test, Anvil/Besu dev node | |
| CI/CD | GitHub Actions / GitLab CI, Docker, Helm | |

---

## 6. Architecture

### 6.1 Hexagonal layout

```mermaid
flowchart LR
    subgraph Inbound
        REST[REST API]
        KC[Kafka Consumers]
        JW[Zeebe Job Workers]
        CL[Chain Listener]
    end

    subgraph Core["domain / application (ports)"]
        UC[Use cases]
        P1[[ChainPort]]
        P2[[TransferRepositoryPort]]
        P3[[EventPublisherPort]]
        P4[[WorkflowPort]]
    end

    subgraph Outbound
        W3[chain-adapter<br/>Web3j]
        MG[(MongoDB)]
        KP[Kafka Producer<br/>via Outbox]
        ZB[Zeebe Client]
    end

    REST --> UC
    KC --> UC
    JW --> UC
    CL --> UC
    UC --> P1 --> W3
    UC --> P2 --> MG
    UC --> P3 --> KP
    UC --> P4 --> ZB
```

Rule: **the domain never imports Web3j, Zeebe, Kafka or Mongo types.** This is what makes A1/A2/A5 swappable.

### 6.2 Components

| Component | Responsibility |
|---|---|
| `api-service` | REST, authN/Z, request validation, starts processes |
| `workflow-workers` | `@JobWorker` handlers; thin: call use cases only |
| `chain-adapter` | Implements `ChainPort`: nonce mgmt, gas, sign, send, receipt, log decoding |
| `chain-listener` | Subscribes to contract events, applies confirmation depth, detects reorgs |
| `projector` | Consumes `chain.events.raw`, updates Mongo projections idempotently |
| `outbox-publisher` | Reads Mongo outbox, publishes to Kafka, marks sent |
| `contracts` | Solidity sources, tests, deployment scripts, ABI/BIN export |

### 6.3 Data ownership

| Data | Store | Authority |
|---|---|---|
| Ownership, escrow balances, settlement state | Chain | **Chain** |
| Process instance state, timers, user tasks | Zeebe + ES/OpenSearch | Camunda |
| Transfer aggregate, audit trail, outbox, processed-event log | MongoDB | Platform (workflow data) |
| Ownership / balance read models | MongoDB | **Projection** of chain |

### 6.4 Reconciliation rules

Applies under A4 (chain is the source of truth).

| # | Rule |
|---|---|
| R1 | If Mongo and chain disagree on ownership/settlement, **chain wins**; Mongo is corrected, never the reverse. |
| R2 | A transfer is `SETTLED` only after the settlement event has ≥ `N` confirmations (configurable per chain). |
| R3 | On timeout, the reconciliation subprocess queries chain by `businessId` (not by stored `txHash` alone): found-and-final → continue; found-not-final → keep waiting; absent → resubmit with same `businessId`. |
| R4 | Reorg: events below the reorg point are marked `orphaned` in the processed-event log; projections are re-applied from the last stable block. |
| R5 | Projection checkpoint `(blockNumber, blockHash)` is stored per contract; mismatch on startup triggers rewind. |
| R6 | A scheduled job compares projection hash vs. on-chain state for a sample of transfers; drift raises an alert and opens a Camunda incident process. |
| R7 | Full rebuild: replay `eth_getLogs` from deployment block into `chain.events.raw` → projector. |

### 6.5 Reliability patterns

- **Transactional outbox** (Mongo multi-document transaction, replica set required): state change + outbox record in one commit; `outbox-publisher` relays to Kafka.
- **Idempotent consumers**: `processed_events` collection keyed by `(txHash, logIndex)` or Kafka `messageId`.
- **Idempotent chain writes**: `businessId` (bytes32) is a contract-level unique key.
- **Zeebe message dedup**: publish messages with `messageId = txHash:logIndex` and a TTL.
- **Nonce management**: single-writer per signer account (partitioned by account key) to avoid nonce gaps.
- **Retries**: job workers use Zeebe retries with backoff; Kafka uses `DefaultErrorHandler` + DLT.

### 6.6 Architecture Decision Records (initial)

| ADR | Decision |
|---|---|
| ADR-001 | Chain is source of truth; Mongo is projection + workflow data |
| ADR-002 | External job workers (not embedded engine) |
| ADR-003 | Hexagonal ports around chain, workflow, messaging |
| ADR-004 | Transactional outbox over dual-write |
| ADR-005 | Confirmation depth + reorg handling in listener, not in contracts |
| ADR-006 | Generated Web3j wrappers committed? **No** — generated at build from `contracts/artifacts` |

---

## 7. Smart Contracts

| Contract | Purpose |
|---|---|
| `AccessRegistry` | Role management (OPERATOR, COMPLIANCE, ADMIN) via OpenZeppelin `AccessControl` |
| `AssetToken` | ERC-721/1155 representation of the asset; transfer restricted to escrow/operator |
| `SettlementEscrow` | Holds asset/funds keyed by `businessId`; executes or cancels settlement |
| `MyToken` | ERC-20 built on OpenZeppelin v5. It has 'owner-only mint()', a hard supply cap, and burning | 
            An optional initial supply is minted to the owner at deployment. |
| `TransferToken` | ERC-20 built on OpenZeppelin v5. It has 'owner-only mint()', a hard supply cap, and burning. The contract is used to transfer ownership of `MyToken` to `SettlementEscrow`.|


**Key design rules**

- Every state-changing function takes `bytes32 businessId`; a mapping rejects reuse (`AlreadyProcessed`).
- Emit rich events (`EscrowFunded`, `SettlementExecuted`, `SettlementCancelled`) with `businessId` **indexed**.
- Pausable; upgrade strategy documented (UUPS proxy or immutable + migration).
- Custom errors instead of revert strings.
- No business logic that needs external data; keep contracts small and auditable.

**Build → Java wrapper pipeline**

```
contracts/src/*.sol ──forge build──▶ out/*.json (ABI + bytecode)
        └──web3j-gradle-plugin / web3j CLI──▶ chain-adapter/target/generated-sources/*.java
```

---

## 8. BPMN Process & Workers

**Process:** `transfer-settlement.bpmn` (key: `transfer-settlement`)

| BPMN element | Type / Job type | Worker behaviour |
|---|---|---|
| Start | Message/None start | Variables: `businessId`, `amount`, `assetId` |
| Validate | Service task `transfer.validate` | Schema + compliance; throws BPMN error on failure |
| Approval gateway | DMN `approval-required` | Threshold rule |
| Manual approval | User task | Candidate group `approvers`; escalation timer |
| Submit escrow | Service task `chain.submit-escrow` | Calls `ChainPort`; idempotent by `businessId` |
| Await confirmation | Message catch `TxConfirmed` + timer boundary (e.g. PT15M) | Correlation key = `businessId` |
| Reconcile | Call activity `reconcile-transfer` | Implements rules R3/R4 |
| Execute settlement | Service task `chain.execute-settlement` | As above |
| Finalize | Service task `transfer.finalize` | Update Mongo, write outbox |
| Compensate | Subprocess / compensation boundary | `chain.cancel-escrow`, `transfer.mark-failed` |

**Worker rules**

1. Workers contain no business logic — they map job variables → use case → result variables.
2. Use `fetchVariables` explicitly; keep process variables small (IDs, not payloads).
3. Distinguish **BPMN errors** (business outcomes) from **technical failures** (retry/incident).
4. Never block a job thread on confirmation waits; use message correlation.

---

## 9. Kafka Topics & Contracts

| Topic | Key | Producer | Consumer(s) | Purpose |
|---|---|---|---|---|
| `chain.events.raw` | `contract:blockNumber` | chain-listener | projector | Decoded raw logs incl. orphan flag |
| `chain.tx.submitted` | `businessId` | workflow-workers (outbox) | monitoring, listener | Tx handed to chain |
| `chain.tx.confirmed` | `businessId` | chain-listener | workflow-workers | Triggers `TxConfirmed` message |
| `chain.tx.failed` | `businessId` | chain-listener | workflow-workers | Triggers compensation |
| `chain.tx.reorged` | `businessId` | chain-listener | workflow-workers | Rewind and resubmit |
| `settlement.events` | `businessId` | outbox-publisher | external consumers | Public domain events |
| `*.dlt` | — | error handler | ops | Dead-letter topics |

**Conventions**

- Envelope: `eventId`, `eventType`, `businessId`, `occurredAt`, `chainId`, `txHash?`, `blockNumber?`, `schemaVersion`, `payload`.
- Schemas in `schemas/` (Avro or JSON Schema) with compatibility checks in CI.
- Partition by `businessId` to preserve per-transfer ordering.

---

## 10. Project Structure
```
smart-contract-bmad/
├── build-logic/                       # convention plugins
│   └── src/main/kotlin/
│       ├── java-conventions.gradle.kts
│       ├── spring-service-conventions.gradle.kts
│       └── quality-conventions.gradle.kts   # spotless, checkstyle, jacoco
├── gradle/
│   └── libs.versions.toml             # single source of dependency versions
├── settings.gradle.kts
├── build.gradle.kts
├── modules/
│   ├── common-domain/                 # pure Java: value objects, domain events, ports
│   ├── common-observability/          # correlation id, logging, tracing
│   ├── contracts/                     # Solidity sources + generated Web3j wrappers
│   │   ├── src/main/solidity/
│   │   └── build.gradle.kts           # web3j plugin
│   ├── chain-adapter/                 # implements ChainPort via Web3j, tx manager, retry
│   ├── chain-listener/                # event subscription, confirmations, reorg handling
│   ├── persistence-mongo/             # documents, repositories, outbox, idempotency store
│   ├── process-definitions/           # BPMN/DMN/forms + deploy task (no Java logic)
│   │   └── src/main/resources/bpmn/
│   ├── process-workers/               # Zeebe job workers (thin; delegate to domain)
│   ├── domain-service/                # use cases / application layer
│   ├── api-gateway/                   # REST controllers, authN/Z, OpenAPI
│   └── app-bootstrap/                 # Spring Boot main(s), wiring, profiles
├── deployment/
│   ├── docker-compose.yaml             # local: zeebe, elastic, mongo(rs), anvil/besu
│   └── helm/
├── docs/
│   ├── prd.md
│   ├── api-spec.md
│   ├── architecture.md
│   ├── architecture-flow.md
│   ├── data-model.md
│   ├── security.md
│   ├── architecture/                  # sharded: tech-stack.md, source-tree.md, coding-standards.md
│   ├── prd/                           # sharded: requirements.md, actors-and-success.md, etc
│   ├── brief/
│   ├── epics/
│   └── stories/
└── .bmad-core/                        # BMAD agents/tasks/templates
```

## Configuration profiles and environment variables

The application supports three Spring profiles: `local`, `test`, and `prod`.

- `local`: safe developer defaults that point to the local Mongo instance without embedded credentials.
- `test`: isolated startup settings that avoid live infrastructure and disable Mongo health checks.
- `prod`: requires externally supplied connection, OIDC issuer/audience, and TLS key/trust material; no real secrets are committed in the repository.

Native local runs bind to `127.0.0.1` and use the local HTTP transport without a default user/password. Health probes remain available, while protected routes fail closed without a valid bearer token and trusted client certificate. The Compose app binds inside its container while its published port remains loopback-only.

Required environment variables for production:

- `MONGODB_URI`
- `CHAIN_RPC_URL`
- `SIGNER_KEY_REF`
- `KEYCLOAK_ISSUER_URI`
- `APP_SECURITY_JWT_AUDIENCE` (or `KEYCLOAK_CLIENT_ID`, which it defaults to)
- `SERVER_SSL_KEY_STORE_PATH`
- `SERVER_SSL_KEY_STORE_PASSWORD`
- `SERVER_SSL_TRUST_STORE_PATH`
- `SERVER_SSL_TRUST_STORE_PASSWORD`

Optional environment variables:

- `MONGODB_DATABASE`
- `MONGODB_USERNAME`
- `MONGODB_PASSWORD`
- `MONGODB_AUTH_DATABASE`
- `MONGODB_SSL_ENABLED`
- `MONGODB_SSL_INVALID_HOSTNAME_ALLOWED`
- `MONGODB_SSL_CERTIFICATE`
- `SERVER_SSL_ENABLED` (must remain `true` in production)
- `SERVER_SSL_CLIENT_AUTH` (must remain `want` so public health probes can omit certificates)
- `CHAIN_ID`
- `CHAIN_CONFIRMATIONS`
- `ESCROW_ADDRESS`
- `ASSET_TOKEN_ADDRESS`
- `KEYCLOAK_SERVER_URL`, `KEYCLOAK_PORT`, `KEYCLOAK_REALM`, `KEYCLOAK_CLIENT_ID` (see Keycloak section below)
- `KEYCLOAK_JWK_SET_URI` (JWK endpoint override when the issuer's front-channel URL differs from the application's internal URL)
- `APP_CORS_ALLOWED_ORIGINS`, `APP_CORS_ALLOWED_METHODS`, `APP_CORS_ALLOWED_HEADERS`, `APP_CORS_ALLOW_CREDENTIALS`, `APP_CORS_MAX_AGE_SECONDS`

The app will fail fast in the `prod` profile if required configuration is missing, and the error message only names the property and environment variable rather than exposing secret values.

### Keycloak OIDC authentication

The API authenticates bearer tokens issued by a Keycloak realm through Spring's OAuth2 resource server. Expected defaults:

| Setting | Default |
|---|---|
| Keycloak server | `http://localhost:7090` (local profile only) |
| Realm | `workslate` |
| Issuer URI | `http://localhost:7090/realms/workslate` (local profile) |
| Client ID | `workslate-api` |
| Audience (`aud`) | the client id |

#### Keycloak setup

1. Run Keycloak on port 7090 (any distribution works; the app only needs HTTP access to the realm):
   `docker run -p 7090:8080 -e KC_BOOTSTRAP_ADMIN_USERNAME=admin -e KC_BOOTSTRAP_ADMIN_PASSWORD=admin quay.io/keycloak/keycloak start-dev --http-port=8080` — or run an existing instance and set `KEYCLOAK_SERVER_URL`/`KEYCLOAK_ISSUER_URI` instead.
2. Create the realm `workslate`.
3. Create the client `workslate-api` (confidential, service accounts enabled for client-credentials, or a public client for the password grant).
4. Because Keycloak access tokens carry `aud: account` by default, add an audience mapper on `workslate-api` that includes `workslate-api` in `aud`, or set `APP_SECURITY_JWT_AUDIENCE` to an audience your tokens already carry.
5. Create the realm roles `user` and `admin` (or client roles on `workslate-api` — both are honored) and assign them to users/service accounts.

#### Obtaining a token and calling secured APIs

```bash
# client-credentials (service account enabled on workslate-api)
TOKEN=$(curl -s http://localhost:7090/realms/workslate/protocol/openid-connect/token \
  -d grant_type=client_credentials \
  -d client_id=workslate-api \
  -d client_secret=<client-secret> | jq -r .access_token)

curl -s https://localhost:443/api/user/profile \
  --cert client.pem --key client-key.pem --cacert ca.pem \
  -H "Authorization: Bearer $TOKEN"
```

Never commit tokens, client secrets, or credentials; the values above are placeholders.

#### Role mapping and route policy

`realm_access.roles` and `resource_access.workslate-api.roles` are converted to `ROLE_*` authorities (uppercased, prefixed, deduplicated) alongside the existing `SCOPE_*` authorities from the `scope` claim. The enforced table:

| Route | Access |
|---|---|
| `GET /actuator/health/**`, `/v3/api-docs/**`, `/api/v3/api-docs/**`, `/swagger-ui*`, `/webjars/**` | Public |
| `/api/user/**` | `ROLE_USER` |
| `/api/admin/**` | `ROLE_ADMIN` |
| `GET /api/orders` | `SCOPE_ORDER_READ` |
| `POST /api/orders` | `SCOPE_ORDER_WRITE` |
| `GET /api/chain/status` | `SCOPE_CHAIN_STATUS_READ` |
| `/api/transfers` (POST, GET /{id}) | Authenticated JWT principal |
| non-health `/actuator/**` | `SCOPE_OPS_READ` |
| everything else, including `/error` | Denied |

Protected routes also require the TLS-verified client certificate described in [Security](docs/security.md). Missing or invalid tokens return `401` with a `WWW-Authenticate` challenge; authenticated callers lacking the role/scope/certificate receive `403`.

#### Verifying against a live Keycloak (Story 5.9)

With Keycloak on `http://localhost:7090` (realm `workslate`, client `workslate-api`, roles `user`/`admin` assigned to a user) and the app running on the `local` profile, obtain a token and exercise the policy. Use a test-only client secret — never commit it or captured tokens:

```bash
# 1. Public routes — no credentials
curl -i http://127.0.0.1:443/actuator/health        # expect: 200
curl -i http://127.0.0.1:443/v3/api-docs            # expect: 200

# 2. Missing token — expect 401 {"error":"unauthorized"} + WWW-Authenticate: Bearer realm="workslate"
curl -i https://127.0.0.1:443/api/user/profile --cacert ca.pem

# 3. Token with the `user` role
TOKEN=$(curl -s http://localhost:7090/realms/workslate/protocol/openid-connect/token \
  -d grant_type=password -d client_id=workslate-api \
  -d client_secret=<client-secret> -d username=<test-user> -d password=<test-password> \
  | jq -r .access_token)

curl -i https://127.0.0.1:443/api/user/profile \
  --cert client.pem --key client-key.pem --cacert ca.pem \
  -H "Authorization: Bearer $TOKEN"                  # expect: 200 {"subject":...}

curl -i https://127.0.0.1:443/api/admin/status \
  --cert client.pem --key client-key.pem --cacert ca.pem \
  -H "Authorization: Bearer $TOKEN"                  # expect: 403 {"error":"forbidden"}

# 4. Same request without the client certificate — expect 403 (mTLS gate)
curl -i https://127.0.0.1:443/api/user/profile --cacert ca.pem \
  -H "Authorization: Bearer $TOKEN"

# 5. Token with the `admin` client role (resource_access.workslate-api.roles) — /api/admin/** returns 200

# 6. Scope-based routes still enforced alongside roles: a token with scope CHAIN_STATUS_READ
curl -i https://127.0.0.1:443/api/chain/status \
  --cert client.pem --key client-key.pem --cacert ca.pem \
  -H "Authorization: Bearer $TOKEN"                  # expect: 403 unless scope present
```

Expected results mirror `KeycloakOidcSecurityTest`: 401 + challenge for missing/invalid tokens, 403 for missing role, scope, or certificate, 200 only when the required `ROLE_*`/`SCOPE_*` authority and a trusted certificate are present. Record sanitized output (paths, statuses, and bodies only — never token values) when capturing verification evidence.

#### JWK-based signature validation (Story 5.10)

Every profile validates signatures the same way: `NimbusJwtDecoder` resolves
the token's `kid` against the configured **JWK Set URI**, then the shared
validator chain checks signature, `exp`/`nbf`, `iss`, `aud`, `sub`, and
`typ`. The JWK Set URI defaults to the issuer's standard Keycloak endpoint
(`<issuer>/protocol/openid-connect/certs`) so there is no hardcoded endpoint
— set `KEYCLOAK_JWK_SET_URI` only when the realm's JWK document is reachable
at a different URL than its front-channel issuer address.

| Profile | Default JWK Set URI |
|---|---|
| `local` / bare launch | `http://localhost:7090/realms/workslate/protocol/openid-connect/certs` |
| `test` | `https://keycloak.test.invalid/realms/workslate/protocol/openid-connect/certs` (env-overridable) |
| `prod` | `<KEYCLOAK_ISSUER_URI>/protocol/openid-connect/certs` |

Key rotation works without redeployment: when a token presents a `kid` not in
the cached set, the decoder refetches the JWK document once, so a realm that
republishes its keys is honored on the next request. If the JWK endpoint is
unreachable, token validation fails closed with `401` — the same response as
any invalid token.

#### Testing without a live Keycloak

Every non-`prod` run mints a ready-to-use development token at startup — no
Keycloak needed. The token is RS256-signed with a `kid` by an ephemeral RSA
key pair created for that JVM run, carries every authority the route policy
checks (`ROLE_USER`, `ROLE_ADMIN`, and all `SCOPE_*` grants), and expires
after 72 hours. The `prod` profile never mints or accepts these tokens.

1. Start the app on the `local` profile:

   ```bash
   SPRING_PROFILES_ACTIVE=local ./gradlew --no-daemon :modules:contracts:bootRun
   ```

   On Windows PowerShell: `$env:SPRING_PROFILES_ACTIVE = "local"`, then
   `.\gradlew.bat --no-daemon :modules:contracts:bootRun`.

2. Copy the token from the startup log line:

   ```
   Local development JWT (72h TTL, all protected routes): <token>
   ```

3. Call protected routes. The mTLS gate still applies, so present the client
   certificate generated under `Workslate-PKI/`:

   ```bash
   TOKEN=<pasted-token>
   curl -i https://127.0.0.1:443/api/user/profile \
     --cert client.pem --key client-key.pem --cacert ca.pem \
     -H "Authorization: Bearer $TOKEN"        # expect: 200
   curl -i https://127.0.0.1:443/api/admin/status \
     --cert client.pem --key client-key.pem --cacert ca.pem \
     -H "Authorization: Bearer $TOKEN"        # expect: 200 — token also carries ROLE_ADMIN
   ```

   Omit `--cert`/`--key` to prove the mTLS gate still denies the request with
   `403`, or drop the `Authorization` header to see the `401` +
   `WWW-Authenticate` challenge.

The minting utility (`JwtTokenUtility`) backs the unit tests:
`JwtTokenUtilityTest` covers per-route token specs, the `kid` header, and the
all-endpoints preset; `JwkSetUriValidationTest` exercises the real
JWK-set decoder against an in-process JWKS endpoint (valid/forged/rotated
keys, expired, `nbf`, unsigned, unsupported algorithm, endpoint outage); and
`KeycloakOidcSecurityTest` covers the full filter chain with a mocked
decoder. The private key never leaves the JVM — restart the app for a fresh
token.

#### Issuing tokens via getAccessToken (Story 5.11)

`POST /api/auth/getAccessToken` mints a signed JWT for registered application
clients. It sits outside the bearer-token route policy (`permitAll`) and
authenticates callers itself with HTTP Basic — the secret never travels in
the request body:

```bash
curl -i https://127.0.0.1:443/api/auth/getAccessToken \
  -u application-client:<client-secret> \
  -H "Content-Type: application/json" \
  -d '{"clientId":"application-client","grantType":"client_credentials"}'
# 200 {"access_token":"<signed-jwt>","token_type":"Bearer","expires_in":259200}
```

`clientId` must match the Basic user name; an optional `"scope"` field
requests a space-delimited subset of the client's granted scopes. Errors are
RFC 9457 problem documents carrying an OAuth2 `error` code: `401`
`invalid_client` (plus a `Basic` challenge) for credential failures, `400`
`invalid_grant`/`invalid_scope` for grant and scope violations.

Clients are provisioned per environment under
`spring.security.jwt.access-token.clients.<client-id>` (`secret`, `scopes`,
`realm-roles`, `client-roles`); an empty registry fails closed and issues no
tokens. Issued tokens are RS256-signed by the application's key pair with the
configured `kid` (`APP_ACCESS_TOKEN_SIGNING_KEY_ID`, default
`workslate-local-dev`) and validate in `local`/`test` through the app's local
decoder. In `prod` the resource server validates against the realm JWK Set
URI, so issued tokens validate only when the signing key's public half is
published there — `JwtTokenUtility.toPublicJwk` produces the document to
publish. `AccessTokenServiceTest` covers auth failures, claims, `kid`, and
JWK validation; `GetAccessTokenApiTest` replays a minted token through the
real filter chain.

## 11. Getting Started

### Project Overview

This repository provides a java 25 Spring Boot foundation for a blockchain-backed settlement platform. The local setup demonstrates infrastructure connectivity and intentionally does not implement production settlement or custody.

### Architecture

See [Architecture](docs/architecture.md) for service boundaries and [Security](docs/security.md) for implemented controls and production limitations.

### Prerequisites

- JDK 25
- Node.js 22 and npm
- Docker with the Compose plugin (for the local stack and end-to-end tests)
- Bash (Git Bash or WSL on Windows)

The Gradle Wrapper pins Gradle 9.9.2. Solidity compilation uses the pinned Hardhat toolchain and downloads Solidity 0.8.30 on first use. No separate Foundry or Web3j CLI installation is needed.

### Build

```bash
npm ci
./gradlew --no-daemon build
```

On Windows PowerShell, use `npm ci` and `.\gradlew.bat --no-daemon build`.

### Local Setup

After installing the project dependencies, start only the application dependencies, then run the application with the local profile:

```bash
docker compose -f deployment/docker-compose.yaml up -d mongodb-setup kafka anvil
SPRING_PROFILES_ACTIVE=local ./gradlew --no-daemon :modules:contracts:bootRun
```

On Windows PowerShell, run the same Compose command, then use `$env:SPRING_PROFILES_ACTIVE = "local"` and `.\gradlew.bat --no-daemon :modules:contracts:bootRun`.

### Docker Setup

```bash
docker compose -f deployment/docker-compose.yaml config
docker compose -f deployment/docker-compose.yaml up --build -d
docker compose -f deployment/docker-compose.yaml ps
```

The default stack contains the application, replica-set MongoDB, Kafka, Kafka UI, and Anvil. Local Kafka runs as a single-node KRaft cluster without ZooKeeper and stores broker data in the `kafka_kraft_data` volume. Existing Kafka/ZooKeeper-era volumes are not reused, migrated, or automatically deleted. Camunda/Elasticsearch services are opt-in with `--profile workflow`. Published ports bind to loopback. Kafka UI is at `http://localhost:8084`.

### Database

MongoDB runs as a single-node `rs0` replica set. On application startup, the versioned Mongo initializer creates the `processed_events`, `outbox`, and `projection_checkpoints` infrastructure collections, the initial `transaction`, `blockchain_transaction`, `wallet`, `asset`, `token`, and `audit_event` collections, and required indexes. Initialization is idempotent and fails startup with a sanitized error if the database is unavailable.

```bash
curl -fsS -u local-dev:local-dev-only http://localhost:443/actuator/health
docker compose -f deployment/docker-compose.yaml exec mongodb mongosh --quiet \
  "mongodb://mongodb:27017/general-contracts?replicaSet=rs0" \
  --eval 'db.getCollectionNames()'
```

### Kafka

```bash
docker compose -f deployment/docker-compose.yaml exec kafka \
  kafka-topics --bootstrap-server kafka:29092 --list
```

With messaging enabled, the app provisions `tokenization.events`, `transfer.events`, `compliance.events`, `settlement.events`, and `blockchain.events`, along with chain-specific topics and matching dead-letter topics. It uses keyed JSON events and retries consumer failures twice after the initial attempt. Inspect them at `http://localhost:8084`.

### Blockchain

Anvil listens on `http://localhost:8545`, uses chain ID `31337`, pre-funds development accounts, and mines a block every 12 seconds.

```bash
curl -s -X POST http://localhost:8545 \
  -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","method":"eth_chainId","params":[],"id":1}'
curl -fsS -u local-dev:local-dev-only http://localhost:443/api/chain/status
```

Anvil keys and balances are public test fixtures. Never use them for real funds.

### Smart Contracts

```bash
npm run contracts:compile
npm run contracts:test
npm run contracts:lint
```

With the Compose stack running, deploy `MyToken` using Anvil's first development account:

```bash
npm run contracts:deploy:local
```

The command reports the deployed address only. It does not expose or print the account's private key, and refuses non-loopback RPC endpoints or a chain ID other than 31337.

### Running Tests

```bash
./gradlew --no-daemon test
./gradlew --no-daemon check
```

On Windows use `.\gradlew.bat`. Default Java tests are isolated from external services.

Integration and API tests are separate from the default unit suite:

```bash
./gradlew --no-daemon integrationTest apiTest
```

Integration tests run JSON-RPC and Kafka round trips against in-process test brokers; API tests validate request input without MongoDB. These do not require Docker.

```bash
bash tests/e2e-smoke.sh
docker compose -f deployment/docker-compose.yaml down
```

The smoke test requires Docker, Node.js/npm (`npm ci`), Bash, and `curl`; it builds and starts an isolated stack, verifies KRaft quorum readiness and the absence of ZooKeeper, checks app/Mongo/Kafka/Anvil, deploys the sample contract, sends an event through Kafka, and removes only its own test containers and volumes on exit. The normal local Compose stack retains named data volumes across `down`; use `docker compose -f deployment/docker-compose.yaml down -v` only when intentionally deleting volumes used by that stack. ZooKeeper-era volumes are unreferenced by the new stack and are not automatically removed; inspect them and manually remove only specific legacy volumes if you choose to reclaim that space. CI builds, scans, and uploads an application image archive; production deployment is not automated by this repository.

### Deployment

CI builds and scans a container image archive but does not deploy it to a production environment. Configure GitHub repository rulesets to require the `verify`, `end-to-end`, and `container` checks before merging protected branches.

### Troubleshooting

- Check `docker compose -f deployment/docker-compose.yaml ps` and `logs <service>` for readiness failures.
- Port conflicts: set `MONGODB_HOST_PORT`, `KAFKA_HOST_PORT`, `ANVIL_HOST_PORT`, `APP_HOST_PORT`, or `KAFKA_UI_HOST_PORT` before running Compose; internal service ports remain unchanged.
- On a fresh Mongo volume, wait for `mongodb-setup` to complete before starting the app. If initialization was interrupted, inspect its logs before removing data.
- If contract compilation cannot download solc, verify network access to Solidity compiler distribution endpoints.
- If a configured chain ID differs from Anvil's 31337, `/api/chain/status` fails clearly instead of reporting a healthy chain.

---

## 12. Testing Strategy

| Level | Scope | Tooling |
|---|---|---|
| Contract unit | Existing `MyToken` ownership and cap behavior | Hardhat |
| Java unit | Request correlation, profiles, startup and Mongo initialization errors | JUnit 5 |
| Adapter integration | Web3j JSON-RPC reads and unavailable endpoint behavior | In-process JSON-RPC server |
| Workflow tests | BPMN paths incl. timers, errors, compensation | Camunda Process Test |
| Messaging integration | JSON producer/consumer round trip | Embedded Kafka |
| API | Input validation at the REST controller | Spring MVC test |
| End-to-end smoke | Compose app, Mongo, Kafka, Anvil health and Kafka event consumption | Docker Compose |

Workflow execution is covered by `TransferLifecycleCamundaProcessTest` (`.\gradlew.bat :modules:process-workers:camundaProcessTest`) against a Camunda 8 instance at `localhost:8080`/`26500`. The reorg/chaos row describes future test coverage; this foundation does not claim those business-flow tests exist yet.

---

## 13. Security & Operations

- Secrets, keys, deployment boundaries, scans, and the distinction between implemented controls and remaining production work are documented in [Security](docs/security.md).
- Dependency updates are automated by Renovate (`renovate.json`); policy, grouping, and maintenance guidelines are in [Dependency management](docs/dependency-management.md).
- Actuator exposes health, metrics, and Prometheus endpoints; only GET health/readiness/liveness probes are public. Protected routes require the documented JWT scopes and trusted client certificate.
- Correlation and transaction identifiers are validated before being copied to response headers and MDC. Do not log request bodies, credentials, signer references, or raw RPC URLs.

---

## 14. BMAD Workflow, Agents & Backlog

### 14.1 Agent roles → artifacts

| BMAD agent | Output in this repo |
|---|---|
| Analyst | `docs/brief.md` |
| PM | `docs/prd.md` (FR/NFR above), epics |
| Architect | `docs/architecture.md`, ADRs, this README's section 6 |
| PO | Validated, sharded epics and stories (`docs/epics`, `docs/stories`) |
| Scrum Master | Story files with full implementation context |
| Dev | Code + tests per story |
| QA | Review notes, test design, risk profile per story |

### 14.2 Epics0

| Epic | Theme | Highlights |
|---|---|---|
| E1 | Foundation | Repo, parent POM, docker-compose, CI, ArchUnit rules |
| E2 | Smart contracts | Access, token, escrow, tests, deploy scripts |
| E3 | Chain adapter | Web3j wrappers, signer port, nonce manager, receipts |
| E4 | Workflow | BPMN, DMN, job workers, error/compensation paths |
| E5 | Messaging & persistence | Outbox, Kafka topics, idempotent consumers |
| E6 | Chain listener & projector | Confirmations, reorgs, checkpoints, rebuild |
| E7 | API & security | REST, OAuth2, OpenAPI, audit |
| E8 | Reconciliation & ops | Rules R1–R7, drift job, dashboards, runbooks |

### 14.3 Example story (SM format)

```markdown
# Story 3.2: Submit escrow transaction idempotently

## Status
Ready for Dev

## Story
As a workflow worker, I want to submit `fundEscrow` once per businessId,
so that retries never create duplicate on-chain effects.

## Acceptance Criteria
1. Before sending, adapter queries chain by businessId; if found, returns existing txHash.
2. Nonce assigned by single-writer per signer account.
3. Reverted tx results in `ChainTxFailedException` mapped to BPMN error.
4. Integration test against Anvil covers retry-after-crash.

## Tasks
- [ ] Add `findByBusinessId` to ChainPort
- [ ] Implement in Web3jChainAdapter
- [ ] Nonce manager with Mongo-backed lock
- [ ] Tests (unit + Testcontainers/Anvil)

## Dev Notes
See architecture §6.4 (R3), §6.5 (idempotent chain writes).
```

---

## 15. Definition of Done

- [ ] Acceptance criteria met and demonstrated
- [ ] Unit + integration tests green; contract tests include negative and fuzz cases
- [ ] BPMN paths covered by workflow tests
- [ ] No domain-layer dependency violations (ArchUnit)
- [ ] Events versioned and schema-checked
- [ ] Logs/metrics/traces carry `businessId` (and `txHash` where applicable)
- [ ] Security review for any signer, role, or contract-permission change
- [ ] ADR added/updated for architectural decisions
- [ ] Docs and runbooks updated

---

## License

This repository is private and has no open-source license. No license is granted
to copy, modify, distribute, or reuse this project. Contact the maintainers for
permission.

## Development workflow

Use GitHub Flow with `master` as the integration branch:

1. Create a short-lived `feature/<description>` or `fix/<description>` branch from `master`.
2. Open a pull request targeting `master`; run the relevant checks and request review before merging.
3. Do not commit directly to `master`.

## FINAL URLS
CAMUNDA_GRPC_ADDRESS: http://localhost:26500
CAMUNDA_REST_ADDRESS: http://localhost:8080
OpenAPI JSON: http://localhost:443/v3/api-docs
OpenAPI YAML: http://localhost:443/v3/api-docs.yaml
Swagger UI: http://localhost:443/swagger-ui.html
## API Gateway (`modules/api-gateway`)

A contract-first gateway surface that is the **only public entry point**:
correlation IDs, request logging, response caching, and rate limiting live
here. It is a library module - the single application entry point is
`GeneralContractApplication` in `modules/contracts`, which scans the gateway
package (`ai.generalcontracts.gateway`), so all gateway beans run in the
same context. Contract interfaces, wire DTOs, and the OpenAPI documentation
live in `modules/api-contracts`. The legacy controllers in
`modules/contracts` were removed; there is no second HTTP surface.

### Path layout

Facade controllers implement the `@HttpExchange` contract interfaces and
serve the original external paths - `/api/*` is the public surface. Facades
delegate through the contract interfaces to `local*Api` adapters in
`modules/contracts` (`ai.generalcontracts.startup.gateway`), which call the
application services in-process - no HTTP hop, no self-proxy, no separate
port (Option A; see `docs/gateway-migration.md`).

| Contract route (external) | Contract | Facade | Delegates to (in-process) |
|---|---|---|---|
| `POST /api/orders` | `OrderApi.create` | `OrdersFacade` | `LocalOrderApi` -> `OrderService` |
| `GET /api/orders` | `OrderApi.getAll` | `OrdersFacade` | `LocalOrderApi` -> `OrderService` |
| `POST /api/transfers` | `TransferApi.create` | `TransfersFacade` | `LocalTransferApi` -> `TransferLifecycleService` |
| `GET /api/transfers/{id}` | `TransferApi.get` | `TransfersFacade` | `LocalTransferApi` -> `TransferLifecycleService` |
| `GET /api/chain/status` | `ChainStatusApi.status` | `ChainStatusFacade` | `LocalChainStatusApi` -> `ChainRpcClient` |

The caller's `Authorization` is enforced by the resource-server chain on the
facade; the adapters read the same `JwtAuthenticationToken` from the
`SecurityContext`, so tenant/principal checks apply unchanged.
`app.transfer.api.enabled=false` removes `/api/transfers` entirely. Gateway
servlet filters cover every request; rate limiting is scoped to `/api/*`.

### OpenAPI

`/v3/api-docs` and Swagger UI document only the contract surface
(`springdoc.paths-to-match: /api/**` in
`modules/contracts/src/main/resources/application.yaml`). The
`@Tag`/`@Operation`/`@ApiResponse`/`@Schema` annotations live on the
api-contracts interfaces and DTOs - `modules/contracts` carries no OpenAPI
configuration. `OpenApiBaselineTest` fails the test suite when the generated
spec drifts from the committed baseline
(`modules/api-gateway/src/test/resources/openapi-baseline.json`); regenerate
it with `-Dopenapi.baseline.update=true`.

### Run

```bash
.\gradlew.bat --no-daemon :modules:contracts:bootRun
```

Then call the gateway surface:

```bash
curl -k https://localhost:443/api/orders
curl -k -H "Authorization: Bearer <jwt>" https://localhost:443/api/transfers/<instructionId>
curl -k https://localhost:443/api/chain/status
```

### Toggles

Each concern is independently toggleable under the `gateway.*` section in
`modules/contracts/src/main/resources/application.yaml`:

- `gateway.logging.enabled` - correlation-ID + request logging filters
  (order: correlation -> logging -> rate limiting -> cache -> service call;
  caching sits at the decorator layer, not as a servlet filter).
- `gateway.cache.enabled` - Caffeine caching of idempotent GETs, per-resource
  `gateway.cache.resources.<name>.ttl` / `max-size`. `Cache-Control: no-cache`
  bypasses the cache; mutating calls evict the resource.
- `gateway.ratelimit.enabled` - Bucket4j token bucket keyed by JWT subject
  (or `client-ip`); `Retry-After`, `X-RateLimit-Limit`, and
  `X-RateLimit-Remaining` headers; per-route overrides under
  `gateway.ratelimit.routes`.

Delegate exceptions (`ResponseStatusException`, validation failures)
propagate through the facade unchanged and render as RFC 9457
`application/problem+json`.

### Adding an endpoint

1. Add a copied DTO under `modules/api-contracts/.../dto` if needed.
2. Add the method to the matching `@HttpExchange` interface (or create a new
   interface per resource/base path) with its OpenAPI annotations.
3. Implement it in the facade under `api-gateway/.../controller` - the facade
   implements the contract interface so signatures cannot drift; re-declare
   the MVC mapping annotations on the implementation.
4. Add a `local*Api` adapter under `startup.gateway` in `modules/contracts`
   that calls the real service and maps DTOs via `ContractApiMapper`.
5. Mirror the new path in `SecurityConfiguration` (the chain denies
   unmatched requests) and, if it is a cacheable GET or needs a different
   rate limit, add the resource under `gateway.cache.resources` /
   `gateway.ratelimit.routes`.
6. Regenerate the OpenAPI baseline (`-Dopenapi.baseline.update=true` on the
   api-gateway tests) and commit the new baseline.


### JWTToken
# API
TokenSpec (record + builder) — issuer, audience, subject, scopes, ttl, keyId, tokenType
generateToken(RSAPrivateKey, TokenSpec) — returns the compact signed JWT
generateKeyPair() — RSA-2048 pair for dev/test
toPublicJwk(RSAPublicKey, keyId) — public JWK to publish in the issuer's JWKS document
localJwtDecoder(RSAPublicKey, issuer, audience) — test decoder that applies the identical jwtValidators chain without issuer discovery
# Note
For a generated token to pass NimbusJwtDecoder.withIssuerLocation(issuer) in a running deployment,
the signing key's public half must be published in that issuer's JWKS document — use toPublicJwk 
to produce it.