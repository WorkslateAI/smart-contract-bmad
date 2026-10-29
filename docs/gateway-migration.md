# API Gateway Migration (Story 3.11)

This document records the contract-first migration: the api-gateway facade is
now the **only public entry point**. Legacy controllers in `modules/contracts`
were removed and their behavior moved behind the contract delegates.

## 1. Assumptions and Option A/B decision

**Decision: Option A — in-process delegation.**

Rationale:

- The gateway and the application ship in one deployment artifact —
  `GeneralContractApplication` (modules/contracts) is the single
  `@SpringBootApplication`, and it component-scans
  `ai.generalcontracts.gateway`. The previous commits already deployed them
  together; there is no separate gateway process to keep.
- An HTTP hop to reach our own service layer (`HttpServiceProxyFactory`
  against a same-process server) would add latency, a failure surface, and an
  internal-only HTTP endpoint set we would still have to lock down.
- In-process calls preserve the `SecurityContext` on the request thread, so
  `JwtAuthenticationToken` based tenant/principal checks transfer to the
  delegates with no header re-propagation.

If the gateway is ever deployed separately, Option B is a mechanical switch:
keep the same `@HttpExchange` interfaces, replace the `local*Api` beans with
`HttpServiceProxyFactory` clients in `GatewayApiConfiguration`, and configure
timeouts under `gateway.downstream.*` (the property prefix is reserved in
`GatewayProperties` design; add it when needed).

Assumptions:

- External callers see no path change: the facade serves the original
  `/api/*` routes, not the transitional `/gateway/api/*` prefix.
- `app.transfer.api.enabled=false` removes `/api/transfers` entirely, same as
  the removed controller's own flag.
- Actuator and swagger paths keep their existing security behavior.

## 2. Legacy-route -> contract -> facade mapping

| Legacy route | Legacy handler | Contract method | Facade | Status |
|---|---|---|---|---|
| `POST /api/orders` | `OrderController.create` | `OrderApi.create` | `OrdersFacade` | covered — delegate `LocalOrderApi` -> `OrderService` |
| `GET /api/orders` | `OrderController.getAll` | `OrderApi.getAll` | `OrdersFacade` | covered — `LocalOrderApi` -> `OrderService` |
| `POST /api/transfers` | `TransferController.create` | `TransferApi.create` | `TransfersFacade` | covered — `LocalTransferApi` -> `TransferLifecycleService` + entitlement guard |
| `GET /api/transfers/{instructionId}` | `TransferController.get` | `TransferApi.get` | `TransfersFacade` | covered — `LocalTransferApi` -> `TransferLifecycleService` |
| `GET /api/chain/status` | `ChainStatusController.status` | `ChainStatusApi.status` | `ChainStatusFacade` | covered — `LocalChainStatusApi` -> `ChainRpcClient` |
| `TransferApiExceptionHandler` (400 invalid_transfer) | controller advice | n/a | `GatewayExceptionHandler.invalidTransfer` | behavior moved into gateway advice |
| `RequestCorrelationFilter` (all routes) | servlet filter | n/a | `CorrelationIdFilter` | consolidated — gateway owns correlation |
| `/gateway/api/*` (transitional prefix) | prior facades | same contracts | same facades at `/api/*` | intentionally dropped — external paths restored to the pre-gateway form |
| `WorkSlateAthenticationFilter` | unregistered dead code | n/a | n/a | intentionally dropped — never wired into any chain |

No gaps: every legacy HTTP route has a contract method, a facade, and an
in-process delegate. `GET /actuator/*`, `/v3/api-docs`, and `/swagger-ui`
are infrastructure, not contract routes; their security rules are unchanged.

## 3. File tree of changes

```
modules/api-contracts/            (source of truth; spring-web + validation + swagger annotations only)
  contracts/TransferApi.java      +@ApiResponses(ProblemDetail), @SecurityRequirement(bearerAuth)
  contracts/OrderApi.java         +@ApiResponses, @SecurityRequirement
  contracts/ChainStatusApi.java   +@ApiResponses, @SecurityRequirement
  contracts/dto/*.java            unchanged — @Schema + Bean Validation

modules/api-gateway/
  controller/{Orders,Transfers,ChainStatus}Facade.java   remounted /gateway/api/* -> /api/*
  filter/CorrelationIdFilter.java                         absorbed X-Request-Id/X-Transaction-Id + safe-identifier validation
  filter/{RequestLoggingFilter,RateLimitFilter}.java      unchanged
  config/FilterConfiguration.java                         correlation+logging global; rate limit /api/*
  config/GatewayApiConfiguration.java                     javadoc only
  config/GatewayOpenApiConfiguration.java                 +bearerAuth security scheme
  error/GatewayExceptionHandler.java                      +IllegalArgumentException -> 400 invalid_transfer
  test/...GatewayIntegrationTest.java                     paths /api/*, +404 +400 tests
  test/...ContractParityTest.java                         facade path == contract base path
  test/...CorrelationIdFilterTest.java                    NEW (ported coverage)
  test/...OpenApiBaselineTest.java                        NEW (baseline drift check)
  test/resources/openapi-baseline.json                    NEW (committed baseline)

modules/contracts/
  startup/controller/                                     DELETED (4 files)
  startup/observability/RequestCorrelationFilter.java     DELETED
  startup/config/filters/WorkSlateAthenticationFilter.java DELETED (dead code)
  startup/gateway/Local{Order,Transfer,ChainStatus}Api.java  delegates now call services, not controllers
  startup/gateway/ContractApiMapper.java                  +toContract(TransferInstruction)
  startup/config/SecurityConfiguration.java               dropped transitional /gateway/api/* matchers
  resources/application.yaml                              ratelimit route + springdoc paths-to-match -> /api
  test/...controller/, ...RequestCorrelationFilterTest    DELETED
  test/...gateway/LocalTransferApiTest.java               NEW (ported controller coverage)
  test/...SecurityConfigurationTest, TransferRouteSecurityTest  updated
```

Also deleted: stale staged-but-removed `ApiGatewayApplication`,
`DownstreamClientConfiguration`, `HeaderPropagationInterceptor` (Option B
leftovers), `OpenApiConfigTest`, and stray `modules/build/` output.

## 4. Build file changes

None required — `modules/api-gateway/build.gradle.kts` already carries
springdoc, Caffeine, and Bucket4j; `modules/api-contracts/build.gradle.kts`
already carries spring-web, validation, and swagger-annotations. The
contracts module already depends on both.

`application.yaml` gateway section (single source of truth — same file
already carries every other app setting):

```yaml
gateway:
  logging:
    enabled: true
  cache:
    enabled: true
    resources:
      orders:        { ttl: 30s, max-size: 100 }
      transfers:     { ttl: 15s, max-size: 500 }
      chain-status:  { ttl: 5s,  max-size: 10 }
  ratelimit:
    enabled: true
    key-strategy: jwt-subject
    capacity: 100
    refill-tokens: 100
    refill-period: 1m
    routes:
      "/api/transfers": { capacity: 20, refill-tokens: 20, refill-period: 1m }

springdoc:
  paths-to-match: /api/**
```

## 5. Migration / rollback plan

Commit order (each independently revertable):

1. `api-contracts`: interfaces + DTOs + OpenAPI annotations (no behavior change).
2. `api-gateway`: facades on `/gateway/api/*` + filters + error handling
   (additive; legacy controllers still live — parity window).
3. Parity verification: run `GatewayIntegrationTest`, `ContractParityTest`,
   `TransferRouteSecurityTest`, `SecurityConfigurationTest` — identical
   status/headers/body on both surfaces.
4. Rewire `local*Api` delegates to services; move `/gateway/api/*` facades
   onto `/api/*`; delete legacy controllers, exception handler, and the
   startup `RequestCorrelationFilter` (this change).
5. Security config + application.yaml cleanup; OpenAPI baseline commit.

Rollback: revert step 5, then step 4 — the controllers return with their
`/api/*` mappings and the facades move back to `/gateway/api/*`. Step 4 is
the only irreversible-looking commit; the controllers' logic is preserved
verbatim inside `LocalTransferApi`/`LocalOrderApi`/`LocalChainStatusApi`, so
restoring them is a file copy, not a rewrite. No feature toggle is needed —
`gateway.logging/cache/ratelimit.enabled` already gate the new behavior, and
`app.transfer.api.enabled` gates the transfer surface exactly as before.

## 6. How to run / verify

```bash
# build everything
./gradlew build

# gateway unit + integration tests (parity, cache, 429, correlation, errors)
./gradlew :modules:api-gateway:test

# app-level security/route tests
./gradlew :modules:contracts:test

# regenerate the OpenAPI baseline after an intentional contract change
./gradlew :modules:api-gateway:test -Dopenapi.baseline.update=true
```

Running the app (`./gradlew :modules:contracts:bootRun`) exposes only
`/api/*` (facades), `/actuator/*`, `/v3/api-docs`, `/swagger-ui` — anything
else is denied by the security chain, and legacy routes not in the contract
return 404.
