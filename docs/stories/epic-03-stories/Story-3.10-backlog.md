## ROLE

**Status:** Closed - descoped by owner decision 2026-12-15: this backlog proposal is not required.
You are a senior Spring Boot engineer. Implement a wrapper layer in front of an
existing Spring Boot application's REST controllers that adds cross-cutting
behavior (logging, caching, rate limiting) WITHOUT modifying any existing
controller or application code.

## PROJECT STRUCTURE (multi-module, [Gradle])
<root>/
modules/
contracts/      <- the EXISTING Spring Boot application (controllers, services,
                   bootJar, web3j, gRPC, security). DO NOT MODIFY.
api-contracts/  <- NEW thin module: @HttpExchange interfaces + copied DTOs
                   only. No Spring Boot app, no business logic, no controllers.
api-gateway/    <- NEW sub-project: the thin wrapper (all new gateway code
                   goes here)

Wire up settings.gradle so that:
- KEEP A SINGLE settings file: `settings.gradle` (Groovy) is authoritative —
  delete `settings.gradle.kts`; Gradle silently ignores the .kts variant when
  both exist.
- Use the flat `:modules:<name>` project layout. Revert the pending
  `:contracts:<name>` parent-nesting — the app project must NOT become the
  parent of api-gateway; it inverts the dependency direction this story
  describes. Restore the renamed doc/Dockerfile task paths to `:modules:*`.
- api-gateway depends on api-contracts (project(":modules:api-contracts")).
- The existing app (modules/contracts) MAY depend on api-contracts later as an
  optional follow-up — never required for the wrapper to work.

## STEP 1 - API-CONTRACTS MODULE (modules/api-contracts)
Derive a declarative client interface from the existing endpoints' request
mappings (method, path, params, headers, request/response DTOs) using Spring's
@HttpExchange. Existing controllers (verified under
modules/contracts/.../controller/):
- OrderController       -> /api/orders        POST create, GET all
- TransferController    -> /api/transfers     POST create, GET /{instructionId}
                         (@ConditionalOnProperty app.transfer.api.enabled)
- ChainStatusController -> /api/chain/status  GET
Rules:
- One interface per controller/resource, annotated with @HttpExchange
  (base path) and @GetExchange / @PostExchange / @PutExchange /
  @DeleteExchange / @PatchExchange on methods
- Use @PathVariable, @RequestParam, @RequestHeader, @RequestBody
- The app is SYNCHRONOUS: controllers return ResponseEntity<T>, List<T>, and
  DTOs (WebFlux is on the classpath but unused by the controllers). Use
  synchronous return types only: DTOs or ResponseEntity<T>. No Mono/Flux.
- JWT auth: controller methods take JwtAuthenticationToken, which CANNOT
  appear in the contract. Mirror it as a passthrough
  @RequestHeader("Authorization") so the gateway forwards the caller's
  bearer token downstream. Document this explicitly.
- Document that /api/transfers exists only when app.transfer.api.enabled=true;
  the facade must tolerate the endpoint being absent downstream.
- Copy the existing DTOs (Orders, TransferRequest, TransferResponse,
  ChainStatus, ...) into api-contracts, with no dependency on controllers,
  services, or repositories. Mirror the DTO shape only.
- Add Javadoc per method noting the endpoint it mirrors
- docs/api-spec.md exists — make the interface consistent with it and list
  any discrepancies you find

## STEP 2 - API-GATEWAY MODULE
Create a Spring Boot sub-project with:
a) Downstream client: build a proxy of each contract interface using
HttpServiceProxyFactory with RestClient — the app is synchronous, do NOT use
WebClient. Configure base URL, connect/read timeouts via
@ConfigurationProperties (gateway.downstream.*) pointing at the running
modules/contracts application.
b) Facade controllers: expose the same paths and methods as the contract, each
delegating to the proxied client. Implement the facade by implementing the
contract interface so signatures cannot drift.
c) Cross-cutting concerns, each independently toggleable by property
(gateway.logging.enabled, gateway.cache.enabled, gateway.ratelimit.enabled):
1. Logging: a filter/interceptor logging method, path, status, latency,
   correlation ID (generate X-Correlation-Id if absent, propagate downstream,
   put in MDC). Mask sensitive headers (Authorization, Cookie) and never log
   bodies by default.
2. Caching: Spring Cache with Caffeine (Redis optional via profile).
   Cache idempotent GETs only. Use a DECORATOR around the proxied client —
   @Cacheable on @HttpExchange interface methods does not fire reliably on
   HttpServiceProxyFactory proxies. Per-resource TTL and max size from
   config. Build keys from path + query + relevant headers. Honor
   Cache-Control: no-cache. Provide an eviction path for mutating calls on
   the same resource.
3. Rate limiting: Bucket4j (or Resilience4j RateLimiter) via a
   OncePerRequestFilter. Key by JWT subject — the app runs as an OAuth2
   resource server and there are no API keys — falling back to client IP;
   make the key strategy configurable. Return 429 with Retry-After and
   X-RateLimit-Remaining / X-RateLimit-Limit headers. Support per-route
   overrides.
   d) Error handling: @RestControllerAdvice mapping downstream errors/timeouts to
   consistent ProblemDetail (RFC 9457) responses (502/503/504 as appropriate).
   HttpServiceProxyFactory throws RestClientResponseException on non-2xx —
   catch it and preserve downstream 4xx status codes AND bodies (the error
   body can be read only once; capture it in the handler).
   e) Ordering: correlation ID -> logging -> rate limiting as servlet filters;
   the facade then delegates to the cache decorator -> downstream client.
   Document that "cache" sits at the decorator layer, not as a servlet filter.

## CONSTRAINTS
- Zero changes to existing controllers, services, or the modules/contracts
  application module
- Java [25], Spring Boot [4.x], constructor injection; Lombok IS already in
  use via the root subprojects block — follow existing style
- No hard-coded URLs or secrets; all configuration lives in application.yml
  with sensible defaults
- Keep code production-grade: no TODO stubs, no unused classes
- Dependency hygiene: the root build.gradle `subprojects {}` block injects
  spring-boot-starter-web, -data-mongodb, camunda, security starters etc.
  into EVERY module and disables bootJar for all of them. Adjust ONLY that
  block (or the api-gateway / api-contracts build files) so api-gateway
  carries web + cache + caffeine + bucket4j + actuator (no mongodb/camunda/
  web3j concerns it does not need) and gets bootJar re-enabled. api-contracts
  stays dependency-light: spring-web (exchange annotations), validation,
  Jackson only. Do not alter dependency behavior for any other module.
- One Gradle settings file only (see PROJECT STRUCTURE)

## TESTING
- Unit tests for the key builder, rate-limit filter, and cache decorator
- Integration tests using MockWebServer or WireMock for the downstream app:
  verify a cache hit avoids the downstream call, the 429 path, correlation ID
  propagation, and downstream error mapping
- A contract test confirming each facade method matches its @HttpExchange
  definition

## DELIVERABLES
1. File tree of the changes
2. Full source for each new/changed file, grouped by module
3. Build file changes (dependencies for spring-boot-starter-web, cache,
   caffeine, bucket4j, actuator, test libs)
4. Create modules/api-gateway/src/main/resources/application.yml with the
   gateway.* toggles and downstream config — NOT in modules/contracts; that
   file is the app's own config and stays untouched
5. Reverted settings.gradle (single file, flat :modules:* layout) plus the
   matching doc/Dockerfile task-path updates
6. Short README section: how to run, how to toggle each concern, and how to
   add a new endpoint to the contract

