## TASK

**Status:** Closed - descoped by owner decision 2026-12-15: this refinement proposal is not required.
Refactor an existing Spring Boot
application so that a contract-first API gateway is the ONLY public entry point.
The api-contracts module defines the endpoints published in OpenAPI. The
legacy REST controllers and their entry points are removed in a controlled
migration. Cross-cutting behavior (logging, caching, rate limiting) lives in
the gateway.

## PROJECT STRUCTURE (multi-module, [Gradle])
<root>/
modules/
api-contracts/   <- source of truth: @HttpExchange interfaces + DTOs
api-gateway/     <- NEW: public entry point, implements the contracts,
applies cross-cutting concerns
<existing-app>/  <- business logic; legacy controllers REMOVED by the end

## Dependencies:
- api-gateway -> api-contracts
- <existing-app> -> api-contracts only if needed for shared DTOs
- api-contracts depends on nothing but spring-web (for annotations) and
  validation/Jackson annotations. No services, repositories, or controllers.

## STEP 1 - API-CONTRACTS MODULE (source of truth)
- Derive one @HttpExchange interface per resource from the existing endpoints
  (method, path, params, headers, request/response DTOs, status codes).
- Use @GetExchange / @PostExchange / @PutExchange / @PatchExchange /
  @DeleteExchange with @PathVariable, @RequestParam, @RequestHeader, @RequestBody.
- Add OpenAPI annotations (@Operation, @ApiResponse, @Schema, @Tag) directly on
  the contract interfaces and DTOs so the interface alone produces the spec.
  Include error responses (ProblemDetail) and security schemes.
- Add Bean Validation annotations on DTOs and parameters.
- If an existing OpenAPI spec exists, diff it against the derived contract and
  list every discrepancy before proceeding.
- Version the module (e.g., /v1 base path) and document the compatibility policy.

## STEP 2 - OPENAPI PUBLICATION
- In api-gateway, use springdoc-openapi to build the spec from the facade
  controllers (which implement the contracts), exposed at /v3/api-docs and
  /swagger-ui.
- Add a build-time check (springdoc-openapi Gradle/Maven plugin) that generates
  openapi.yaml and fails the build if it differs from the committed baseline,
  so contract changes are always intentional.
- The published spec must list ONLY contract-defined endpoints.

## STEP 3 - API-GATEWAY MODULE
a) Facade controllers implement the api-contracts interfaces (signatures cannot
drift) and carry @RestController plus the cross-cutting hooks.
b) Backend integration, DECISION POINT. Choose one and justify it:
Option A (in-process): facades call the existing application services
directly through a module dependency. Use this if legacy controllers are
deleted and the app no longer exposes HTTP.
Option B (remote): facades call the existing app through HttpServiceProxyFactory
clients built from the same contracts, with timeouts in
gateway.downstream.*. The app keeps internal-only endpoints, not exposed publicly.
Default to Option A if the app and gateway deploy together, and Option B
if they deploy separately. State the choice and the reason.
c) Cross-cutting concerns, each toggleable (gateway.logging.enabled,
gateway.cache.enabled, gateway.ratelimit.enabled):
1. Logging: correlation ID (generate X-Correlation-Id if absent, put in MDC,
   propagate downstream), log method, path, status, latency. Mask
   Authorization/Cookie. No bodies by default.
2. Caching: Spring Cache + Caffeine (Redis via profile). Idempotent GETs
   only, per-resource TTL/size from config, keys from path + query + relevant
   headers, honor Cache-Control: no-cache, evict on mutating calls.
3. Rate limiting: Bucket4j in a OncePerRequestFilter, keyed by API key /
   principal / IP, per-route overrides, 429 with Retry-After and
   X-RateLimit-* headers.
   d) Error handling: @RestControllerAdvice returning ProblemDetail (RFC 9457);
   map downstream failures to 502/503/504 and preserve 4xx.
   e) Order: correlation ID -> logging -> rate limiting -> cache -> backend call.

## STEP 4 - LEGACY CONTROLLER REMOVAL (phased, reversible)
1. Inventory every existing @RestController/@Controller, @RequestMapping route,
   servlet/filter entry point, and any other HTTP listener. Produce a table
   mapping each legacy route -> contract method -> facade, with status
   (covered / gap / intentionally dropped).
2. Stop if any route has no contract coverage and report the gaps.
3. Remove legacy controllers only after parity tests pass, in separate commits
   per controller so each can be reverted.
4. Move any logic found inside controllers (validation, mapping, exception
   handling) into the gateway facade or the service layer, so no behavior is lost.
5. Ensure the app module exposes no public HTTP surface afterward (Option A) or
   only internal/actuator endpoints (Option B), and update security config,
   component scanning, and any gateway/ingress routes accordingly.
6. Confirm no references remain (imports, tests, docs, Postman collections,
   Spring Security matchers, CORS config).

## CONSTRAINTS
- Java [25], Spring Boot [4.x], constructor injection, no Lombok unless
  already used.
- No hard-coded URLs or secrets; configuration in application.yml with defaults.
- Preserve external behavior: same paths, methods, status codes, payloads
  (unless a discrepancy is explicitly approved).
- No TODO stubs, no dead code.

## TESTING
- Parity tests: for each legacy endpoint, run identical requests against the
  legacy controller (before removal) and the new facade; assert identical
  status, headers that matter, and body.
- Contract test: every facade method matches its @HttpExchange definition and
  appears in the generated OpenAPI spec.
- Unit tests: cache key builder, rate-limit filter, correlation ID filter.
- Integration tests (WireMock/MockWebServer for Option B, Spring test slices for
  Option A): cache hit avoids backend call, 429 path, correlation ID
  propagation, error mapping.
- Negative test: legacy routes not in the contract return 404.

## DELIVERABLES
1. Assumptions and the Option A/B decision with rationale
2. Legacy-route -> contract -> facade mapping table, with gaps
3. File tree of changes per module
4. Full source for new/changed files, grouped by module
5. Build file changes and sample application.yml
6. Migration/rollback plan (commit order, feature toggle if useful)
7. README: how to run, toggle concerns, add an endpoint to the contract,
   regenerate and verify the OpenAPI baseline
8. Single Source of Truth application.yaml 