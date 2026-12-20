# Docker deployment

Local Docker Compose stack for the application and its infrastructure,
including camunda 8.10 orchestration and connectors. For the production TLS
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
                │ camunda-data-init ──► orchestration       │
                │   (unified Zeebe+Operate+Tasklist, H2)    │
                │                    └─────► connectors     │
                └──────────────────────────────────────────┘
                network: smart-contract (bridge, service-name DNS)
                volumes: mongodb_data kafka_kraft_data
                         camunda camunda-data
```

All workers run inside `app`; there are no separate worker containers. The Camunda
client in `app` points at `orchestration:26500` (gRPC) and `orchestration:8080`
(REST). The Camunda services are part of the default stack, and `app` waits for
the orchestration gateway to become healthy before starting.

## Services

| Service | Image | Host port (default) | Purpose |
| --- | --- | --- | --- |
| `app` | built from `Dockerfile` | `APP_HOST_PORT` → 443 | Application API + Camunda workers |
| `keycloak` | `quay.io/keycloak/keycloak:26.8` | `KEYCLOAK_HOST_PORT` → 7090 | Dev OIDC issuer |
| `mongodb` / `mongodb-setup` | `mongo:9.0` | `MONGODB_HOST_PORT` → 27017 | Persistence, `rs0` replica set |
| `kafka` | `confluentinc/cp-kafka:8.4.1` | `KAFKA_HOST_PORT` → 9092 | Eventing (no ZooKeeper) |
| `kafka-ui` | `provectuslabs/kafka-ui:v0.7.2` | `KAFKA_UI_HOST_PORT` → 8084 | Topic inspection |
| `anvil` | `ghcr.io/foundry-rs/foundry:v1.10.1` | `ANVIL_HOST_PORT` → 8545 | Local chain RPC |
| `camunda-data-init` | `camunda/camunda:${CAMUNDA_VERSION}` | — | One-shot volume permission fixer |
| `orchestration` | `camunda/camunda:${CAMUNDA_VERSION}` | `ZEEBE_GATEWAY_HOST_PORT` → 26500, `ZEEBE_REST_HOST_PORT` → 8088, `ZEEBE_MONITORING_HOST_PORT` → 9600 | Unified Zeebe + Operate + Tasklist, H2 secondary storage |
| `connectors` | `camunda/connectors-bundle:${CAMUNDA_CONNECTORS_VERSION}` | `CONNECTORS_HOST_PORT` → 8086 | Outbound/inbound connector runtime |

Every long-running service except `kafka-ui` has a health check (`kafka-ui`,
`mongodb-setup`, and `camunda-data-init` have none — the latter two are
one-shot jobs). `orchestration` waits for
`service_completed_successfully` on `camunda-data-init`, and `connectors` waits
for `service_healthy` on `orchestration`. `app` also waits for `orchestration`
so its embedded workers start only after the gateway is ready. All long-running services
use `restart: unless-stopped` and `no-new-privileges`; `app` and
`orchestration` get a 30s graceful-stop window.

There is no Elasticsearch service — the default H2 config needs no secondary
storage cluster; see *Camunda configuration* below for alternatives. Connector
secrets go in `connector-secrets.txt` (git-ignored). The shared `.env` is used
by Compose for image, port, and configuration-file interpolation, but it is
intentionally not injected wholesale into the Camunda runtimes: generic
application settings such as `SERVER_PORT` and `SERVER_SSL_ENABLED` otherwise
override Camunda's own Spring Boot configuration. Add Camunda-specific runtime
variables through a `docker-compose.override.yaml` service `environment` block;
add connector secrets through `connector-secrets.txt`.

camunda 8.10 only exposes prefixed environment variables as connector secrets.
Name each entry `SECRETS_<secret-name>=<value>`; a connector reference such as
`{{secrets.slackToken}}` resolves from `SECRETS_slackToken`. Unprefixed entries
are still injected into the container environment, but the connector secret
provider intentionally ignores them.

## Environment configuration

Copy `.env` to `deployment/.env` and adjust. Compose reads
`.env` from this directory automatically; `.env` is git-ignored. The example
file documents every overridable variable — host ports plus the `app` settings
(`SERVER_*`, `MONGODB_*`, `KAFKA_*`, `CHAIN_*`, `CAMUNDA_*`, `LOG_LEVEL`).
Secrets must come from `.env` or the environment — never commit them. The
`prod` profile refuses to start without its required properties (see
`SECURITY.md`).

## Camunda configuration

Camunda services read their application settings from YAML mounted by Docker
Compose. The Connectors YAML is kept inline under `configs` in
`docker-compose.yaml`; the orchestration container mounts the selected file from
`configuration/` into `/usr/local/camunda/config/application.yaml`. Mounted
files can use Spring `${VARIABLE:default}` placeholders, but runtime values must
be supplied through a service-specific `environment` block in
`docker-compose.override.yaml` rather than by injecting the shared `.env` file.
For end-user usage see the official [Camunda 8 Self-Managed Docker Compose docs](https://docs.camunda.io/docs/self-managed/quickstart/developer-quickstart/docker-compose/).

### Switching secondary storage

Set `ORCHESTRATION_CONFIG_FILE` in `.env` to one of the provided samples in
`configuration/`:

- `application-h2.yaml` (default, file-based H2 — no external database needed)
- `application-mysql.yaml`
- `application-mariadb.yaml`
- `application-postgresql.yaml`
- `application-mssql.yaml`
- `application-oracle.yaml`
- `application-opensearch.yaml`

Copy a sample and adjust the JDBC URL/credentials for your environment, then
restart the profile. The `application-opensearch.yaml` sample expects an
OpenSearch instance reachable at `http://opensearch:9200`; OpenSearch is not
bundled, so point the URL at an existing instance or add one via a
`docker-compose.override.yaml` on the `smart-contract` network — see
[configure secondary storage with Docker Compose](https://docs.camunda.io/docs/self-managed/quickstart/developer-quickstart/docker-compose/secondary-storage/).

### JDBC drivers

The Camunda image automatically loads any `.jar` dropped into `/driver-lib`.
The writable `driver-lib/` folder next to the compose file is mounted into the
orchestration container — copy the vendor JDBC driver there before starting
(e.g. `driver-lib/mysql-connector-j-9.0.0.jar`). This is required for MySQL and
Oracle; PostgreSQL, MariaDB, SQL Server, and H2 drivers are already bundled in
the image — see [supported JDBC driver versions](https://docs.camunda.io/docs/self-managed/concepts/databases/relational-db/rdbms-support-policy/#bundled-drivers).

### Enabling multi-tenancy

The default setup runs with basic authentication and an unprotected API. To
enable multi-tenancy, protect the API and switch on the tenancy checks by
creating a `docker-compose.override.yaml` next to the compose file:

### Lightweight configuration

The lightweight `docker-compose.yaml` runs with basic authentication and an unprotected API. To enable multi-tenancy, protect the API and switch on the tenancy checks by creating a `docker-compose.override.yaml` next to the compose file:

```yaml
services:
  orchestration:
    environment:
      - CAMUNDA_SECURITY_AUTHENTICATION_UNPROTECTEDAPI=false
      - CAMUNDA_SECURITY_MULTITENANCY_CHECKSENABLED=true
      - CAMUNDA_SECURITY_MULTITENANCY_APIENABLED=true
  connectors:
    environment:
      - CAMUNDA_CLIENT_AUTH_METHOD=basic
      - CAMUNDA_CLIENT_AUTH_USERNAME=demo
      - CAMUNDA_CLIENT_AUTH_PASSWORD=demo
```
Then start the stack with `docker compose up -d` and
Then manage tenants through the Orchestration Cluster API (or the admin UI at
`http://localhost:8088/admin` — the REST host port):
 
```bash
# create a tenant
curl -u demo:demo -X POST http://localhost:8088/v2/tenants \
  -H 'Content-Type: application/json' -d '{"tenantId": "tenant-a", "name": "Tenant A"}'
# assign the demo user to it
curl -u demo:demo -X PUT http://localhost:8088/v2/tenants/tenant-a/users/demo
```

API clients — including `app` — must authenticate with basic auth once the API
is protected (`camunda.client.auth.method=basic` plus username and password in
the Camunda client SDKs). The full `docker-compose-full.yaml` instead protects
the API through Keycloak; there only the tenancy check flags need to be added
to `.env` and tenants are managed with an OAuth token.

## Local deployment

```bash
# Full local stack (app + infrastructure + camunda 8.10)
docker compose -f deployment/docker-compose.yaml up --build -d
# for MCP Server
docker compose --profile mcp up
# Status / logs
docker compose -f deployment/docker-compose.yaml ps
docker compose -f deployment/docker-compose.yaml logs -f smart-contract-app
docker compose -f deployment/docker-compose.yaml logs -f orchestration connectors
```
## Recreate Conatiner service
```bash
docker compose -f deployment/docker-compose.yaml up --build -d --force-recreate smart-contract-mcp-server
```

## Shutdown and restart

```bash
docker compose -f deployment/docker-compose.yaml stop          # stop, keep containers+volumes
docker compose -f deployment/docker-compose.yaml start         # resume
docker compose -f deployment/docker-compose.yaml restart orchestration # restart one service
docker compose -f deployment/docker-compose.yaml restart connectors # restart one service
docker compose -f deployment/docker-compose.yaml down          # remove containers+networks
docker compose -f deployment/docker-compose.yaml down -v       # also delete data volumes
```

Spring's `server.shutdown: graceful` (20s) and the orchestration container's
orderly shutdown run inside the 30s `stop_grace_period` before SIGKILL.

## Data reset

`docker compose -f deployment/docker-compose.yaml down -v` wipes all state
(MongoDB, Kafka, Camunda). The Camunda volumes are `camunda` and
`camunda-data`; to reset only Camunda state,
`docker volume rm smart-contract_camunda smart-contract_camunda-data`
after `down` (project name `smart-contract`).

## Troubleshooting

- **Service stuck starting**: `docker compose ... ps` shows health status;
  inspect with `docker compose ... logs <service>`. The orchestration container
  typically needs 30–90s for its first boot.
- **Operate/Tasklist UIs**: both are served by the unified orchestration
  container — open `http://localhost:8088/operate` and
  `http://localhost:8088/tasklist` (the REST host port).
- **App can't reach Zeebe**: check `docker compose ... ps` and the orchestration
  logs. `app` waits for the orchestration gateway health check before starting.
- **Port already in use**: override the `*_HOST_PORT` variables in `.env`.
- **Stale state after image change**: `up --build -d` rebuilds `app`; add
  `down -v` for a clean infra slate.
- **Camunda API rejects calls with auth errors**: the mounted
  `configuration/application-h2.yaml` sets
  `camunda.security.authentication.unprotectedApi: true` — no credentials are
  needed anywhere. If you switch `ORCHESTRATION_CONFIG_FILE` or turn
  authentication on, the app's client, the smoke script, and the
  Operate/Tasklist UIs all need matching credentials.
- **CRLF script errors**: `mongodb-setup` strips carriage returns from
  `init-replica-set.sh`; keep it mounted read-only.

## Automated validation

- `bash tests/e2e-smoke.sh` — base stack smoke (health, security headers, Kafka, MongoDB, chain RPC).
- `bash tests/e2e-workflow.sh` — workflow profile smoke: compose validation, service health, app-to-orchestration reachability, BPMN deploy + instance completion via the Camunda v2 REST API, and persistence across an orchestration container recreate.
- `./gradlew :modules:process-workers:camundaProcessTest` — process tests against a running Camunda 8 (`localhost:8080` REST / `localhost:26500` gRPC).


### Full configuration

The full `docker-compose-full.yaml` already protects the API through Keycloak, so only the tenancy checks need to be switched on. Add the following to `.env`:

```bash
CAMUNDA_SECURITY_MULTITENANCY_CHECKSENABLED=true
CAMUNDA_SECURITY_MULTITENANCY_APIENABLED=true
```

Then start the stack with `docker compose -f docker-compose-full.yaml up -d` and manage tenants through the Orchestration Cluster API with an OAuth token (or the Orchestration Cluster Admin UI at `http://localhost:8080/admin`):

```bash
TOKEN=$(curl -s -X POST 'http://localhost:18080/auth/realms/camunda-platform/protocol/openid-connect/token' \
  -d 'grant_type=client_credentials' -d 'client_id=orchestration' -d 'client_secret=secret' | jq -r .access_token)
# create a tenant
curl -X POST http://localhost:8080/v2/tenants -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"tenantId": "tenant-a", "name": "Tenant A"}'
# assign the demo user to it
curl -X PUT http://localhost:8080/v2/tenants/tenant-a/users/demo -H "Authorization: Bearer $TOKEN"
```
