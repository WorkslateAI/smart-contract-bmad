# Docker deployment

Local Docker Compose stack for the application and its infrastructure,
including the optional Camunda 8.9.18 workflow profile. For the production TLS
and secret-handling contract see `SECURITY.md`; for the containerization
baseline see `docs/architecture/camunda-container-inventory.md`.

## Architecture

```
                       127.0.0.1-published ports only
                ┌──────────────────────────────────────────┐
   host ───────►│ app (Spring Boot, :443 plain HTTP)        │
                │ keycloak (dev IdP)                        │
                │ mongodb (replica set rs0) + mongodb-setup │
                │ kafka (KRaft) + kafka-ui                  │
                │ anvil (local EVM, chain-id 31337)         │
                │ ── profile: workflow ──                   │
                │ elasticsearch ──► zeebe ──► operate       │
                │                    └─────► tasklist       │
                └──────────────────────────────────────────┘
                network: smart-contract (bridge, service-name DNS)
                volumes: mongodb_data kafka_kraft_data
                         elasticsearch_data zeebe_data
```

All workers run inside `app`; there are no separate worker containers. The Camunda
client in `app` points at `zeebe:26500` (gRPC) and `zeebe:8080` (REST) and
connects lazily, so the base stack works with or without the `workflow`
profile.

## Services

| Service | Image | Host port (default) | Purpose |
| --- | --- | --- | --- |
| `app` | built from `Dockerfile` | `APP_HOST_PORT` → 443 | Application API + Camunda workers |
| `keycloak` | `quay.io/keycloak/keycloak:26.4` | `KEYCLOAK_HOST_PORT` → 7090 | Dev OIDC issuer |
| `mongodb` / `mongodb-setup` | `mongo:8.0` | `MONGODB_HOST_PORT` → 27017 | Persistence, `rs0` replica set |
| `kafka` | `confluentinc/cp-kafka:7.9.0` | `KAFKA_HOST_PORT` → 9092 | Eventing (no ZooKeeper) |
| `kafka-ui` | `provectuslabs/kafka-ui:v0.7.2` | `KAFKA_UI_HOST_PORT` → 8084 | Topic inspection |
| `anvil` | `ghcr.io/foundry-rs/foundry:v1.3.1` | `ANVIL_HOST_PORT` → 8545 | Local chain RPC |
| `elasticsearch` | `elasticsearch:8.13.0` | `ELASTICSEARCH_HOST_PORT` → 9200 | Zeebe exporter store (`workflow`) |
| `zeebe` | `camunda/zeebe:8.9.18` | `ZEEBE_GATEWAY_HOST_PORT` → 26500, `ZEEBE_REST_HOST_PORT` → 8088, `ZEEBE_MONITORING_HOST_PORT` → 9600 | Workflow engine (`workflow`) |
| `operate` | `camunda/operate:8.9.18` | `OPERATE_HOST_PORT` → 8081 | Process monitoring UI (`workflow`) |
| `tasklist` | `camunda/tasklist:8.9.18` | `TASKLIST_HOST_PORT` → 8082 | Human tasks UI (`workflow`) |

Every service has a health check; `operate`/`tasklist` wait for
`service_healthy` on `zeebe` and `elasticsearch`. All long-running services
use `restart: unless-stopped` and `no-new-privileges`; `app` and `zeebe` get
a 30s graceful-stop window.

## Environment configuration

Copy `.env` to `deployment/.env` and adjust. Compose reads
`.env` from this directory automatically; `.env` is git-ignored. The example
file documents every overridable variable — host ports plus the `app` settings
(`SERVER_*`, `MONGODB_*`, `KAFKA_*`, `CHAIN_*`, `CAMUNDA_*`, `LOG_LEVEL`).
Secrets must come from `.env` or the environment — never commit them. The
`prod` profile refuses to start without its required properties (see
`SECURITY.md`).

## Local deployment

```bash
# Base stack (app + infra, no Camunda UI)
docker compose -f deployment/docker-compose.yml up --build -d

# Full stack including Camunda 8.9.18
docker compose -f deployment/docker-compose.yml --profile workflow up --build -d

# Status / logs
docker compose -f deployment/docker-compose.yml ps
docker compose -f deployment/docker-compose.yml logs -f app
docker compose -f deployment/docker-compose.yml logs -f zeebe operate tasklist
```

## Shutdown and restart

```bash
docker compose -f deployment/docker-compose.yml stop          # stop, keep containers+volumes
docker compose -f deployment/docker-compose.yml start         # resume
docker compose -f deployment/docker-compose.yml restart zeebe # restart one service
docker compose -f deployment/docker-compose.yml down          # remove containers+networks
docker compose -f deployment/docker-compose.yml down -v       # also delete data volumes
```

Spring's `server.shutdown: graceful` (20s) and Zeebe's orderly shutdown run
inside the 30s `stop_grace_period` before SIGKILL.

## Data reset

`docker compose -f deployment/docker-compose.yml down -v` wipes all state
(MongoDB, Kafka, Elasticsearch, Zeebe). The `workflow` profile volumes are
`elasticsearch_data` and `zeebe_data`; to reset only Camunda state,
`docker volume rm smart-contract_zeebe_data smart-contract_elasticsearch_data`
after `down` (project name `smart-contract`).

## Troubleshooting

- **Service stuck starting**: `docker compose ... ps` shows health status;
  inspect with `docker compose ... logs <service>`. Zeebe typically needs
  30–90s for its first boot.
- **Operate/Tasklist show no processes**: they read Zeebe's exported indices;
  confirm `elasticsearch` is healthy and
  `CAMUNDA_*_ZEEBEELASTICSEARCH_PREFIX` matches Zeebe's `zeebe-record` prefix.
- **App can't reach Zeebe**: Zeebe only runs under `--profile workflow`. The
  app still starts without it; start the profile to run workflows.
- **Port already in use**: override the `*_HOST_PORT` variables in `.env`.
- **Stale state after image change**: `up --build -d` rebuilds `app`; add
  `down -v` for a clean infra slate.
- **Camunda API rejects calls with auth errors**: the dev stack runs
  `CAMUNDA_SECURITY_AUTHENTICATION_UNPROTECTED_API=true` — no credentials are
  needed anywhere. If you turn authentication on, the app's client, the smoke
  script, and Operate/Tasklist all need matching credentials.
- **CRLF script errors**: `mongodb-setup` strips carriage returns from
  `init-replica-set.sh`; keep it mounted read-only.

## Automated validation

- `bash tests/e2e-smoke.sh` — base stack smoke (health, security headers, Kafka, MongoDB, chain RPC).
- `bash tests/e2e-workflow.sh` — workflow profile smoke: compose validation, service health, app-to-Zeebe reachability, BPMN deploy + instance completion via the Zeebe v2 REST API, and persistence across a Zeebe container recreate.
- `./gradlew :modules:process-workers:camundaProcessTest` — process tests against a running Camunda 8 (`localhost:8080` REST / `localhost:26500` gRPC).
