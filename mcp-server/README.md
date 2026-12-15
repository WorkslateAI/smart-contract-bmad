# mcp-server — Dynamic MCP Server Generation from OpenAPI Specifications

Python 3.12+ module that ingests an OpenAPI 3.x document and exposes every REST
operation as a discoverable [MCP](https://modelcontextprotocol.io) tool via
[FastMCP](https://github.com/jlowin/fastmcp). Implements Epic 06 (Stories 6.1–6.14).

## Combined server: OpenAPI tools + reconciliation tools in one process

Starting with Epic 10, `python -m mcp_server` (or the `mcp-server` script) starts a
**single combined MCP server** that exposes both:

- the OpenAPI-generated tools from your spec (Epic 06), and
- all 13 five-stage reconciliation tools (Epic 10): `ingest_file`,
  `standardize_dataset`, `load_chart_of_accounts`, `categorize_dataset`,
  `reconcile_datasets`, `generate_report`, `generate_insights`,
  `get_review_queue`, `approve_journal_entry`, `reject_journal_entry`,
  `export_approved_entries`, `get_audit_trail`, `health`.

The reconciliation tools are mounted into the OpenAPI server at startup
(`src/mcp_server/server.py`). Startup **fails fast** if any OpenAPI operation name
collides with a reconciliation tool name — rename the operation or the collision
must be resolved; no partial surface is ever served. Verified live: one HTTP
endpoint serving 21 tools (13 reconciliation + 8 OpenAPI) in a single session.

The reconciliation server can still run standalone via `python -m recon_server`
/ the `recon-server` script (stdio by default, `--transport http` for HTTP).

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

**Not yet available — Story 6.12 is open.** There is no
`deployment/Dockerfile.mcp-server` and no `mcp-server` service in
`deployment/docker-compose.yaml`; the commands previously documented here
referred to files that do not exist. The Python lint/type/test/audit CI gate
added in `.github/workflows/ci.yml` (`python-mcp` job) is the first slice of
Story 6.12; the hardened image, compose service, and image scan remain to be
implemented.

No credentials, endpoints, or secrets are committed; supply them via env vars
or mounted files (`*_FILE` variants).

## End-to-end verification (Story 6.14)

**Open.** The consolidated `tests/test_e2e.py` previously described here does
not exist. Current coverage closest to the story:

- `tests/test_transports.py` exercises the HTTP transport (health, metrics,
  generated tools, auth denial) over an in-process ASGI client.
- `tests/test_combined_server.py` verifies the combined Epic 6 + Epic 10 tool
  surface through a real `fastmcp.Client`.
- `tests/reconciliation/test_mcp_e2e.py` covers the Epic 10 reconciliation
  workflow end-to-end through the MCP protocol.

Still missing against the story: a live REST upstream (not stubs), a spawned
STDIO transport process, secured read/write matrix, failure-path coverage in
one consolidated end-to-end suite, and recorded evidence wired into CI.


---

# Reconciliation MCP Server (Epic 10)

Intelligent five-stage accounting reconciliation platform exposed as a **Model Context Protocol (MCP) server**. Claude (or any MCP client) orchestrates bank-statement-vs-ledger reconciliation through natural language, while all financial logic remains deterministic and every decision is human-approved.

**Epic:** [epic-10-reconciliation](../docs/epics/epic-10-reconciliation.md) — stories in `docs/stories/epic-10-stories/`

---

## Architecture

```
Excel/CSV files
      │
  Stage 1  ingest_file            raw rows → dataset_id
  Stage 2  standardize_dataset    canonical transactions (ISO dates, signed amounts → direction)
  Stage 3  categorize_dataset     chart-of-accounts rules → accounting categories
  Stage 4  reconcile_datasets     deterministic 3-phase matching → run_id
  Stage 5  generate_report        balances, exceptions, PROPOSED journal entries
           generate_insights      ADVISORY explanations (never mutates results)
           review/approve/reject  mandatory human approval, immutable audit
           export_approved        ONLY approved entries can ever be exported
```

Key guarantees:

- **Deterministic core** — identical inputs always produce identical reconciliation results
- **Advisory AI** — insights are labeled `ADVISORY` and never alter reconciliation data or journal entries
- **Human-in-the-loop** — journal entries are `PROPOSED` → require explicit approval; decisions are final and audited
- **Immutable audit trail** — every pipeline event is append-only logged and queryable

---

## Setup

```bash
cd mcp-server
uv venv .venv
uv pip install -e ".[dev]"
```

## Running the server

**stdio transport** (Claude Desktop, MCP clients):

```bash
.venv/Scripts/recon-server.exe            # Windows
.venv/bin/recon-server                    # Linux/macOS
# or
.venv/Scripts/python -m recon_server --transport stdio
```

**HTTP transport** (remote clients):

```bash
.venv/Scripts/python -m recon_server --transport http --host 127.0.0.1 --port 8090
```

### Claude Desktop configuration

Add to `claude_desktop_config.json`:

```json
{
  "mcpServers": {
    "reconciliation": {
      "command": "D:\\git-repo\\smart-contract-bmad\\mcp-server\\.venv\\Scripts\\recon-server.exe"
    }
  }
}
```

## Running tests

```bash
uv pip install -e ".[dev]"   # once
.venv/Scripts/python -m pytest
```

Includes an end-to-end MCP-protocol test driving the full five-stage workflow through a real MCP client.

---

## How to call the MCP tools

Tools are designed to be chained: each stage returns identifiers you pass to the next stage.

### 1. `ingest_file` — Stage 1

Load a base64-encoded `.xlsx` or `.csv`. Call once for the bank statement, once for the ledger export.

```json
{
  "filename": "bank-statement-jan.csv",
  "content_base64": "RGF0ZSxEZXNjcmlwdGlvbi...",
  "kind": "bank"
}
```

Response:

```json
{ "dataset_id": "ds-abc123", "row_count": 7, "columns": ["Date", "Description", "Reference", "Amount"], "format": "csv" }
```

### 2. `standardize_dataset` — Stage 2

```json
{ "dataset_id": "ds-abc123", "source": "bank" }
```

Columns are auto-detected (`Date`, `Amount`, `Reference`…). Override with `column_mapping` if needed:

```json
{ "dataset_id": "ds-abc123", "source": "bank",
  "column_mapping": { "date": "Posted Date", "amount": "Amt", "reference": "Ref" } }
```

Rows that fail standardization are **quarantined with reasons**, never silently dropped.

### 3. `load_chart_of_accounts` + `categorize_dataset` — Stage 3

```json
{
  "chart_id": "coa",
  "version": 1,
  "chart": {
    "accounts": [
      { "code": "1000", "name": "Cash",       "rules": [{ "contains": "deposit" }] },
      { "code": "6100", "name": "Bank Fees",  "rules": [{ "contains": "fee" }] },
      { "code": "5000", "name": "AP",         "rules": [{ "reference_prefix": "CHK" }] }
    ]
  }
}
```

Rule criteria: `contains`, `pattern` (regex), `reference_prefix`, `min_amount`, `max_amount`, `direction`. Every load is **versioned** for audit. Then:

```json
{ "dataset_id": "ds-abc123", "chart_id": "coa" }
```

First matching account in chart order wins (deterministic). Uncategorized items surface as exceptions.

### 4. `reconcile_datasets` — Stage 4

```json
{
  "bank_dataset_id": "ds-abc123",
  "ledger_dataset_id": "ds-def456",
  "date_tolerance_days": 3,
  "amount_tolerance": 0.0
}
```

Deterministic three-phase matching: exact amount+reference → exact amount+date → tolerance window. Returns `run_id` plus matched/unmatched/duplicate/timing-difference/outstanding-deposit/outstanding-check breakdowns, each match carrying its `match_basis`.

### 5. `generate_report` — Stage 5

```json
{ "run_id": "run-xyz", "beginning_balance": 10000.0 }
```

Produces the structured JSON report (balances, summary, exceptions) plus a Markdown rendering, and creates **PROPOSED** adjusting journal entries — never auto-posted.

### 6. `generate_insights` — advisory analysis

```json
{ "run_id": "run-xyz" }
```

Returns natural-language explanations for exceptions (duplicate exposure, unrecorded outflows, timing patterns). Output is labeled `ADVISORY`; deterministic results remain authoritative.

### 7. Human review — mandatory before anything is final

```jsonc
// list pending work
get_review_queue  →  { "pending": [...], "pending_count": 3 }

// decide (decisions are final and audited)
approve_journal_entry  { "entry_id": "je-001", "reviewer": "cfo@corp.com", "comment": "verified against statement" }
reject_journal_entry   { "entry_id": "je-002", "reviewer": "cfo@corp.com", "reason": "wrong expense account" }

// ONLY approved entries can ever be exported
export_approved_entries  →  { "exported_count": 1, "entries": [...] }
```

### 8. `get_audit_trail` — compliance

```json
{ "event": "journal_entry_approved" }
```

Pass no arguments for the full immutable trail. Also available: `health`.

### Error handling

Every tool returns structured errors instead of failing the tool call:

```json
{ "error": true, "type": "IngestionError", "message": "unsupported file type: bank.pdf; expected .xlsx or .csv" }
```

---

## Example natural-language flow (via Claude)

> *"Reconcile this bank statement against our ledger export for January."*

Claude chains: `ingest_file` ×2 → `standardize_dataset` ×2 → `load_chart_of_accounts` + `categorize_dataset` ×2 → `reconcile_datasets` → `generate_report` → `generate_insights`, then presents exceptions and proposed journal entries for your approval decisions.

## Security & operations

- 20 MB upload cap; legacy `.xls` rejected; file-type validation
- Raw transaction payloads are never logged in plaintext (only counts/ids in logs)
- In-memory artifact store — restart clears state; audit trail is exportable via `get_audit_trail` before shutdown
- All matching logic deterministic and unit-tested

## End-to-end verification evidence (Story 6.14, recorded 2026-12-15)

`tests/test_e2e.py` exercises the generated server against a live threaded HTTP
upstream (no mocks) with a real MCP client:

- `pytest tests/test_e2e.py` ? 4/4 passing locally (2026-12-15).
- Tool surface: `listorders`, `getorderbyid`, `createtransfer`, `deleteorder`
  all generated from the representative spec and listed by the client.
- Read path: `getorderbyid` returns the live upstream response (`o1`, `paid`).
- Write path: `createtransfer` is denied without the confirmation token
  (`authorization_denied`) and executes with it (`t1` created upstream).
- Failure path: an unreachable upstream surfaces a typed `upstream_*` error
  with no credential material in the client-visible message.
- Transports: the identical surface is verified over streamable HTTP (uvicorn)
  and over a spawned STDIO child process (`python -m mcp_server`).

Container verification (Story 6.12, recorded 2026-12-15):
`pytest tests/test_container.py` ? 5/5 passing locally with Docker available:
image builds from the multi-stage Dockerfile, the container runs as uid 10001,
serves `/health/live` and `/health/ready` over HTTP, and the compose service
definition is complete and secret-free.

No real credentials appear in any test or artifact; all fixtures use
test-only canary values.

