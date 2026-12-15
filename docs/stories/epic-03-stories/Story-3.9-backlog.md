# TASK: Integrate OpenAPI (Code-First) into the `contracts` module

**Status:** Closed - descoped by owner decision 2026-12-15: this backlog proposal is not required.

## Context
- Framework: Spring Boot 4.x (Spring Framework 7, Jakarta EE 11, java 25+)
- Library: **springdoc-openapi 3.x** (the 3.x line is the one built for Spring Boot 4; 2.x will not work)
- Approach: **Code-First**. The OpenAPI spec is generated at runtime from the code
  (controllers, DTOs, annotations). Do NOT hand-write or commit an openapi.yaml/json as the source of truth.
- Scope: ONLY the  `contracts` module. Do not modify other modules unless a parent/BOM change is strictly required.

## Step 0 — Discover before changing anything
1. Inspect the build tool (Maven or Gradle) and the root/parent build files.
2. Inspect `contracts`'s dependencies and determine the web stack:
    - Reactive (Spring Cloud Gateway server-webflux, or spring-boot-starter-webflux) → use `springdoc-openapi-starter-webflux-ui`
    - Servlet (Spring Cloud Gateway server-webmvc, or spring-boot-starter-web) → use `springdoc-openapi-starter-webmvc-ui`
    - Never include both.
3. Check whether Spring Security is present in the module (this affects the endpoint whitelist in Step 4).
4. Find the existing controllers/routes in the module. Report what you found before proceeding.

## Step 1 — Dependency
- Look up the latest stable **3.0.x** release of `org.springdoc:<chosen-starter>` on Maven Central. Do not guess or use a SNAPSHOT/milestone/RC.
- Add it to `contracts` only (pin the version in the parent's dependencyManagement/version catalog if the project already uses one).
- Remove any legacy `springdoc-openapi-ui`, `springdoc-openapi-starter-*` 1.x/2.x, or springfox dependencies if present.

## Step 2 — Configuration (`application.yml`)
Configure explicitly, so the paths are predictable:

```yaml
springdoc:
  api-docs:
    enabled: true
    path: /v3/api-docs
  swagger-ui:
    enabled: true
    path: /swagger-ui.html
    operations-sorter: method
    tags-sorter: alpha
    display-request-duration: true
  paths-to-match: /api/**        # adjust to the module's real API prefix
```
- Use profile-based overrides so Swagger UI and api-docs can be disabled in `prod`
  (e.g. `application-prod.yml` sets both `enabled: false`) unless I say otherwise.

## Step 3 — Code-first OpenAPI definition
1. Create a `@Configuration` class (e.g. `OpenApiConfig`) in the module's config package that exposes an `OpenAPI` bean with:
    - `Info`: title ("API Gateway"), version (read from the build/app version, not hard-coded), description
    - `Server` entries (relative `/` by default; env-specific URLs via properties)
    - Security scheme (e.g. Bearer JWT) ONLY if the gateway actually uses authentication
2. Annotate the module's controllers and DTOs using `io.swagger.v3.oas.annotations`:
    - `@Tag` on controllers
    - `@Operation(summary, description)` and `@ApiResponse`/`@ApiResponses` on endpoints
    - `@Schema(description, example)` on DTO fields
3. Keep annotations minimal and meaningful. Do not annotate what springdoc infers correctly.
4. Optional (only if this is a Cloud Gateway aggregating downstream services): ask me whether to
   aggregate downstream services' `/v3/api-docs` into the gateway's Swagger UI via
   `springdoc.swagger-ui.urls[...]`. Do not implement this without my confirmation.

## Step 4 — Security / routing (only if applicable)
- If Spring Security is present, permit (unauthenticated, non-prod profiles only):
  `/v3/api-docs/**`, `/swagger-ui.html`, `/swagger-ui/**`, `/webjars/**` (if required)
- If Cloud Gateway routes could shadow these paths, make sure they are not intercepted by a catch-all route.

## Step 5 — Constraints
- Don't change business logic, route definitions, or public API behavior.
- Don't add libraries beyond what is needed.
- Keep changes small and reviewable; list every file touched.

---

# VERIFICATION PHASE (REQUIRED — do not declare done until every check passes)

Run each check and report the **actual command and output**, marked PASS/FAIL. If any check fails, fix and re-run.

| # | Check | How | Expected |
|---|-------|-----|----------|
| 1 | Dependency resolution | `mvn -pl api-gateway dependency:tree` (or `gradle :api-gateway:dependencies`) | One springdoc 3.x starter only; no springdoc 1.x/2.x, no springfox |
| 2 | Clean build | `mvn -pl api-gateway -am clean verify` (or Gradle equivalent) | BUILD SUCCESS, all existing tests still pass |
| 3 | App starts | Run the module and watch the logs | Starts on Spring Boot 4 with no springdoc/Jackson/classpath errors |
| 4 | OpenAPI JSON | `curl -i http://localhost:<port>/v3/api-docs` | HTTP 200, `application/json`, contains `"openapi":"3.x"`, `info.title`, and the module's real paths |
| 5 | OpenAPI YAML | `curl -i http://localhost:<port>/v3/api-docs.yaml` | HTTP 200, valid YAML |
| 6 | Swagger UI | `curl -i -L http://localhost:<port>/swagger-ui.html` and `/swagger-ui/index.html` | HTTP 200 (after redirect), HTML page |
| 7 | Spec content | Parse the JSON (e.g. `jq '.paths | keys'`) | Every controller endpoint appears; tags, summaries and DTO schemas match annotations |
| 8 | Spec validity | Validate with an OpenAPI validator (e.g. `npx @redocly/cli lint` or swagger-parser) | No errors |
| 9 | Try-it-out | Pick one endpoint and execute it via the Swagger UI path or an equivalent curl | Response matches the documented schema |
| 10 | Security (if applicable) | Call the docs endpoints without credentials | 200 in dev profile; blocked/404 in `prod` profile |
| 11 | Prod toggle | Start with `--spring.profiles.active=prod` | `/v3/api-docs` and `/swagger-ui.html` are not served |
| 12 | Regression | Hit 1–2 existing gateway routes | Behavior unchanged |

Add an automated test that guards this:
- A `@SpringBootTest` + `WebTestClient` (reactive) or `MockMvc` (servlet) test asserting
  `GET /v3/api-docs` returns 200 and contains the expected paths. Include it in check #2.

## Final report format
1. Detected stack (webflux/webmvc) and why that starter was chosen
2. Exact dependency coordinates and version added
3. List of files created/modified
4. Verification table (#1–#12) with PASS/FAIL and evidence
5. Final URLs (api-docs JSON/YAML, Swagger UI) and how to disable them in prod
6. Open questions or risks (e.g. downstream spec aggregation, security whitelist)