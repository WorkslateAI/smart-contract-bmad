# mcp-server — Dynamic MCP Server Generation from OpenAPI Specifications

Python 3.12+ module that ingests an OpenAPI 3.x document and exposes every REST
operation as a discoverable [MCP](https://modelcontextprotocol.io) tool via
[FastMCP](https://github.com/jlowin/fastmcp). Implements Epic 06 (Stories 6.1–6.14).

## Design decisions (recorded from story open questions)

- **Module location:** `mcp-server/` — a top-level self-contained module
  directory; no Java/Gradle/Solidity files are touched.
- **Dependency/environment manager:** standard `pip` + `pyproject.toml`
  (hatchling backend). `uv` and Poetry were considered; plain pip keeps the CI
  and Docker story dependency-free. Version floors are pinned in
  `pyproject.toml`; the container build resolves and pins transitive deps.
- **Composition fallback (Story 6.4):** `allOf` schemas whose parts all resolve
  to objects are merged (properties + required lists unioned); any non-object
  `allOf`, and all `oneOf`/`anyOf`, map to a Pydantic smart-union (`Union[...]`)
  — first-match validation. Circular `$ref`s terminate in a permissive
  `dict`/free-form field marked `x-circular-ref` rather than recursing forever.
- **MCP-client-to-server authentication (Story 6.7):** deferred. The epic
  requirements cover *upstream* REST authentication only; protecting the MCP
  tool surface itself is out of scope for this epic. The HTTP listener should
  be bound to a trusted interface or fronted by a gateway in production.
- **Resource URIs / prompt names (Story 6.10):** resources are published at
  `openapi://spec` (sanitized spec) and `openapi://tools` (tool catalog);
  prompts are generated per operation as `guide_<tool_name>` with the
  operation's required arguments as slots.
- **Compose integration (Story 6.12):** the `mcp-server` compose service runs
  behind the `mcp` profile (`docker compose --profile mcp up`), matching the
  existing `workflow` profile convention.

## Layout (clean architecture)

```
src/mcp_server/
  config/          externalized settings + credential resolution (no code reach-in)
  parsing/         spec loading/validation, $ref resolution, normalized model
  generation/      Pydantic argument models, tool registration, resources, prompts
  execution/       async HTTPX request building + retrying executor
  security/        upstream auth strategies, credential sources, authz policy
  transport/       stdio + streamable-HTTP runners, health endpoints
  observability/   error taxonomy, structured JSON logging, metrics
  server.py        composition root (wires every layer)
```

Layer rule: `transport → generation → execution/security → parsing/config`.
Lower layers never import higher ones; cross-layer data flows only through the
normalized model (`parsing/model.py`).

## Setup

```powershell
# From the repository root
cd mcp-server
python -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -e ".[dev]"
```

## Configuration (all externalized — nothing hardcoded)

| Env var | Required | Default | Purpose |
| --- | --- | --- | --- |
| `MCP_SPEC_SOURCE` | yes | — | Local file path or `http(s)://` URL of the OpenAPI 3.x JSON/YAML doc |
| `MCP_UPSTREAM_BASE_URL` | yes | — | Base URL of the REST backend the tools call |
| `MCP_TRANSPORT` | no | `stdio` | `stdio` or `http` (streamable HTTP) |
| `MCP_HTTP_HOST` / `MCP_HTTP_PORT` / `MCP_HTTP_PATH` | no | `0.0.0.0` / `8090` / `/mcp` | HTTP listener binding |
| `MCP_TLS_CA_BUNDLE` | no | system CAs | PEM CA bundle used to verify the upstream server certificate |
| `MCP_TLS_CLIENT_CERT` / `MCP_TLS_CLIENT_KEY` | for mTLS | — | Client identity presented to the upstream (PEM; key required when cert is set) |
| `MCP_TLS_CLIENT_KEY_PASSWORD` | no | — | Passphrase for an encrypted client key |
| `MCP_TLS_INSECURE` | no | `false` | Dev-only: disable upstream certificate verification (mutually exclusive with `MCP_TLS_CA_BUNDLE`) |
| `MCP_REQUEST_TIMEOUT` / `MCP_CONNECT_TIMEOUT` | no | `30` / `10` | Upstream request timeouts (seconds) |
| `MCP_MAX_CONNECTIONS` / `MCP_MAX_CONCURRENT` | no | `100` / `50` | Pool size / in-flight call bound |
| `MCP_RETRY_ATTEMPTS` / `MCP_RETRY_BACKOFF` | no | `2` / `0.5` | Retries for idempotent methods + backoff base (s) |
| `MCP_LOG_JSON` / `MCP_LOG_LEVEL` | no | `true` / `INFO` | Structured logging |
| `MCP_OTEL_ENABLED` | no | `false` | Reserved OpenTelemetry hook (disabled by default) |
| `MCP_CONFIRMATION_TOKEN` | for sensitive ops | — | Token callers must pass as `confirmation_token` to run confirm-gated ops |
| `MCP_AUTHZ_POLICY` | no | `{"default_write": "deny", "rules": []}` | JSON authorization policy document |
| `MCP_BEARER_PASSTHROUGH` | no | `false` | Forward the inbound request's `Authorization` header to upstream (`MCP_CRED_<SCHEME>_TOKEN` becomes an optional fallback) |

### Upstream credentials

Credentials resolve only from environment variables or mounted secret files —
never from the spec or code. For each `securityScheme` named `<SCHEME>`:

- `apiKey` → `MCP_CRED_<SCHEME>_API_KEY` (or `MCP_CRED_<SCHEME>_API_KEY_FILE`)
- `http` bearer → `MCP_CRED_<SCHEME>_TOKEN` (or `..._FILE`); when
  `MCP_BEARER_PASSTHROUGH=true` the inbound request's `Authorization` header is
  used instead and the env var is an optional fallback
- `oauth2` (client credentials) → `MCP_CRED_<SCHEME>_CLIENT_ID`,
  `MCP_CRED_<SCHEME>_CLIENT_SECRET` (or `..._FILE`),
  `MCP_CRED_<SCHEME>_TOKEN_URL` (optional override of the spec's token URL)

`<SCHEME>` is the scheme name upper-cased with non-alphanumerics as `_`.

### Authorization policy

`MCP_AUTHZ_POLICY` is a JSON document:

```json
{
  "default_write": "deny",
  "rules": [
    {"methods": ["POST", "PUT", "PATCH", "DELETE"], "paths": ["/admin/**"], "action": "deny"},
    {"methods": ["POST"], "paths": ["/transfers"], "action": "confirm"},
    {"tags": ["payments"], "action": "confirm"}
  ]
}
```

- `default_write`: `deny` (default) or `allow` for non-safe methods unmatched by rules.
- `action`: `allow`, `deny`, or `confirm` (requires `confirmation_token` arg equal to `MCP_CONFIRMATION_TOKEN`).
- Operations marked `x-irreversible: true` or `x-financial: true` in the spec are always `confirm`-gated.

## Start the server

1. Open PowerShell, then enter the module directory and activate the virtual
   environment created during setup:

   ```powershell
   cd mcp-server
   .\.venv\Scripts\Activate.ps1
   ```

2. Configure the OpenAPI document and upstream REST API. This repository
   includes `api-docs.json`, so a local startup can use:

   ```powershell
   $env:MCP_SPEC_SOURCE = "api-docs.json"
   $env:MCP_UPSTREAM_BASE_URL = "https://localhost"
   ```

   Alternatively, place the same values in `mcp-server/.env`:

   ```dotenv
   MCP_SPEC_SOURCE=api-docs.json
   MCP_UPSTREAM_BASE_URL=https://localhost
   MCP_TRANSPORT=stdio
   ```

   Do not commit `.env` files containing credentials or environment-specific
   endpoints. If the upstream requires authentication, also configure the
   matching `MCP_CRED_*` variables described above.

3. Start the server with the default `stdio` transport for local MCP clients:

   ```powershell
   mcp-server
   ```

   `stdio` mode does not expose a browser URL; connect the MCP client process
   directly to the `mcp-server` command.

4. To expose streamable HTTP instead, set the transport before starting:

   ```powershell
   $env:MCP_TRANSPORT = "http"
   $env:MCP_HTTP_HOST = "127.0.0.1"
   $env:MCP_HTTP_PORT = "8090"
   mcp-server
   ```

   The MCP endpoint is then available at `http://127.0.0.1:8090/mcp`.

Use `python -m mcp_server` instead of `mcp-server` if the console script is
not on the virtual environment's `PATH`.

Health endpoints (HTTP mode only): `GET /health/live`, `GET /health/ready`,
`GET /metrics` (per-tool counters/latency, JSON).

## Test / lint / type-check

```powershell
pytest                 # unit + integration tests
ruff check .           # lint
ruff format --check .  # formatting
mypy                   # static types
```

## Docker

```powershell
docker build -f deployment/Dockerfile.mcp-server -t mcp-server .
docker compose -f deployment/docker-compose.yaml --profile mcp up mcp-server
```

No credentials, endpoints, or secrets are committed; supply them via env vars
or mounted files (`*_FILE` variants).

## End-to-end verification (Story 6.14)

`tests/test_e2e.py` boots the generated server from a representative fixture
spec (`tests/fixtures/sample-api.yaml`) against a stub upstream, lists tools
with a real `fastmcp.Client`, exercises a read call, a confirm-gated write
(denied without / allowed with token), upstream failure mapping, and both
transports (in-memory STDIO-equivalent client + HTTP over uvicorn).
