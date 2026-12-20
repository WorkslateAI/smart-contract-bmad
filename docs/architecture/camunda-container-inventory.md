# Camunda Containerization Inventory

Analysis of the existing deployment for containerization of Camunda 8.10.13. This
document is the baseline for the remaining Epic-9 work: every service, port,
environment variable, and image that the Docker stack must preserve, plus the
incompatibilities found and fixed during containerization.

## Application services and workers

| Component | Source | Role |
| --- | --- | --- |
| `modules:contracts` Spring Boot app | `deployment/Dockerfile` builds `contracts-0.0.1-SNAPSHOT.jar` | API, Camunda client (`camunda.client.grpc-address`/`rest-address` in `modules/contracts/src/main/resources/application.yaml`), job workers (`TransferLifecycleCamundaWorkers`, `OrderWorker`), workflow starters/correlators |
| `modules:process-definitions` | `src/main/resources/**/bpmn`, `src/main/resources/processes` | BPMN resources packaged in the app image and deployed by the Camunda Spring starter |
| `modules:process-workers` | `TransferLifecycleCamundaWorkers.java` | Job worker beans consumed via the in-app Zeebe client |

No standalone worker containers exist; all workers run inside the single
`app` container.

## Camunda and infrastructure components

| Service | Image (before) | Image (after) | Ports | Notes |
| --- | --- | --- | --- | --- |
| Zeebe broker + gateway | `camunda/zeebe:8.10.13` | unchanged | `26500` gRPC, `8080` REST, `9600` monitoring | `workflow` profile; Elasticsearch exporter enabled |
| Operate | `camunda/operate:8.10.13` | unchanged | `8080` (published as `OPERATE_HOST_PORT`, default 8081) | `workflow` profile |
| Tasklist | `camunda/tasklist:8.10.13` | unchanged | `8080` (published as `TASKLIST_HOST_PORT`, default 8082) | `workflow` profile |
| Elasticsearch | `docker.elastic.co/elasticsearch/elasticsearch:8.13.0` | unchanged | `9200` (published as `ELASTICSEARCH_HOST_PORT`) | `workflow` profile, single-node, security off (dev) |
| Keycloak | `quay.io/keycloak/keycloak:latest` | `quay.io/keycloak/keycloak:26.4` | `8080` → host `KEYCLOAK_HOST_PORT` (7090) | `start-dev`, bootstrap admin from env |
| MongoDB | `mongo:latest` | `mongo:8.0` | `27017` → `MONGODB_HOST_PORT` | single-node replica set `rs0` |
| mongodb-setup | `mongo:8.0` | same | none | one-shot `rs.initiate` job |
| Kafka (KRaft) | `confluentinc/cp-kafka:7.9.0` | unchanged | `9092` → `KAFKA_HOST_PORT` | broker+controller, no ZooKeeper |
| kafka-ui | `provectuslabs/kafka-ui:v0.7.2` | unchanged | `443` → `KAFKA_UI_HOST_PORT` (8084) | read-only dynamic config |
| Anvil (Foundry) | `ghcr.io/foundry-rs/foundry:v1.3.1` | unchanged | `8545` → `ANVIL_HOST_PORT` | local EVM chain, chain-id 31337 |
| app | built from `deployment/Dockerfile` | unchanged | `443` → `APP_HOST_PORT` | plain HTTP in the local profile |

All published ports bind to `127.0.0.1` only; the internal `smart-contract`
bridge network carries service-to-service traffic by DNS name.

## Application environment variables (container runtime)

Set on the `app` service in `deployment/docker-compose.yaml`; each maps to a
placeholder in `application.yaml`.

| Variable | Purpose |
| --- | --- |
| `SPRING_PROFILES_ACTIVE` | `local` for the dev stack |
| `SERVER_PORT` / `SERVER_ADDRESS` / `SERVER_SSL_ENABLED` | plain HTTP on `443` internally |
| `MONGODB_URI` / `MONGODB_DATABASE` | replica-set connection string |
| `KAFKA_BOOTSTRAP_SERVERS` | `kafka:29092` (internal listener) |
| `APP_MESSAGING_ENABLED` / `APP_KAFKA_ENABLED` / `APP_PERSISTENCE_INITIALIZE` | feature switches |
| `CHAIN_RPC_URL` / `CHAIN_ID` / `SIGNER_MODE` | Anvil + local signer |
| `CAMUNDA_GRPC_ADDRESS` / `CAMUNDA_REST_ADDRESS` | `http://zeebe:26500` / `http://zeebe:8080` |
| `KEYCLOAK_*` | issuer URI composition for the local profile |

## Configuration files

- `deployment/Dockerfile` — two-stage Temurin build, non-root runtime.
- `deployment/docker-compose.yaml` — full stack including `workflow` profile.
- `deployment/init-replica-set.sh` — mounted into `mongodb-setup`.
- `../../deployment/.env` — documented template for host ports and secrets;
  copy to `deployment/.env` (git-ignored) to override.
- `deployment/SECURITY.md` — production TLS contract (unchanged).
- `modules/contracts/src/main/resources/application.yaml` — env placeholders.

## Infrastructure dependencies

- Docker named volumes: `mongodb_data`, `kafka_kraft_data`,
  `elasticsearch_data`, `zeebe_data`.
- Single bridge network `smart-contract`.
- Zeebe requires Elasticsearch before export begins; Operate and Tasklist
  require both Zeebe and Elasticsearch healthy.
- The `app` does not hard-depend on Zeebe: the stack must start without the
  `workflow` profile (CI smoke runs without it), and the Camunda client
  reconnects lazily.

## Existing image versions

Captured above. `keycloak` and `mongo` were floating on `latest`; they are now
pinned so builds are reproducible.

## Incompatibilities found and fixed during analysis

1. `CAMUNDA_OPERATE_ELASTSEARCH_URL` and `CAMUNDA_TASKLIST_ELASTSEARCH_URL`
   were misspelled (`ELASTSEARCH`) and ignored by the images. Replaced with
   `CAMUNDA_OPERATE_ELASTICSEARCH_URL` / `CAMUNDA_TASKLIST_ELASTICSEARCH_URL`
   plus the `*_ZEEBEELASTICSEARCH_URL` / `*_ZEEBEELASTICSEARCH_PREFIX` pairs
   the components need to read Zeebe's exported indices.
2. `operate` and `tasklist` published `127.0.0.1:8081:443` / `8082:443`; both
   containers serve HTTP on `8080`, so nothing was reachable. Host ports now
   map to container port `8080`.
3. Zeebe's REST gateway port `8080` was not published, so `CAMUNDA_REST_ADDRESS`
   and external `zbctl`/REST checks had no loopback endpoint. Published as
   `ZEEBE_REST_HOST_PORT` (default `8088`).
4. `keycloak` and `mongo` used mutable `latest` tags — now pinned.
5. `zeebe`, `operate`, and `tasklist` had no health checks and no restart
   policy; `depends_on` used startup order only. Readiness checks and
   `service_healthy` conditions added.
6. No `.env.example` existed and `.env` was not git-ignored — fixed.
7. Keycloak bootstrap credentials were hardcoded in the Compose file — now
   externalized via `KEYCLOAK_ADMIN` / `KEYCLOAK_ADMIN_PASSWORD`.
8. The Keycloak healthcheck's `$status` shell variable was blanked by Compose
   interpolation, so the check never evaluated the HTTP status — escaped as
   `$$status`.
9. Zeebe 8.10 auto-enables the unified `camundaexporter`, which defaults its
   Elasticsearch URL to `localhost:9200`; unreachable in-container, it blocked
   broker readiness — `CAMUNDA_DATA_SECONDARYSTORAGE_*` now targets
   `elasticsearch:9200`. Operate/Tasklist 8.10 consume the unified exporter's
   indices; the legacy `ElasticsearchExporter` is kept for `zeebe-record`.
10. Zeebe 8.10 rejects unauthenticated API calls by default
    (`/v2/deployments` returned 400 on a null Authentication). The dev stack
    sets `CAMUNDA_SECURITY_AUTHENTICATION_UNPROTECTED_API=true`, matching the
    app's credential-free client and the unauthenticated Elasticsearch setup.

No runtime behavior was changed by the analysis itself; fixes land in the
subsequent stories.
