# Dependency Management with Renovate

This repository uses [Renovate](https://docs.renovatebot.com/) to keep dependencies current.
Configuration lives in [`renovate.json`](../renovate.json) at the repository root.

## What Renovate scans

Renovate auto-detects the package managers used in this repository:

| Ecosystem | Files | Renovate manager |
|---|---|---|
| Gradle (Groovy + Kotlin DSL, version catalog) | `build.gradle`, `**/build.gradle.kts`, `gradle/libs.versions.toml`, `settings.gradle` | `gradle` |
| Gradle wrapper | `gradle/wrapper/gradle-wrapper.properties` | `gradle-wrapper` |
| npm (Hardhat toolchain, OpenZeppelin) | `package.json`, `package-lock.json` | `npm` |
| Docker | `deployment/Dockerfile` | `dockerfile` |
| Docker Compose (Keycloak, Mongo, Kafka, Camunda, Anvil images) | `deployment/docker-compose.yaml` | `docker-compose` |
| GitHub Actions | `.github/workflows/*.yml` | `github-actions` |
| Python / PEP 621 (MCP server) | `mcp-server/pyproject.toml`, `uv.lock` | `pep621` |

Note: this repository does not use Maven (`pom.xml`); Java dependencies are managed
through Gradle and the `gradle/libs.versions.toml` version catalog.

## Update policy

| Update type | Behavior |
|---|---|
| `patch`, `minor` | PR opened on schedule; **manual merge** after CI passes (`automerge: false`) |
| `major` | PR held until approved in the Dependency Dashboard (`dependencyDashboardApproval`) |
| Gradle wrapper | Requires dashboard approval so release notes are reviewed first |
| Vulnerability alerts | Opened immediately (off-schedule), labelled `security` |

- **Schedule:** PRs are raised `before 6am on monday`.
- **Labels:** `dependencies`, `automated` (plus `security` on vulnerability PRs).
- **Dependency Dashboard:** enabled — a pinned issue lists all detected
  dependencies, pending updates, and major updates awaiting approval.

## Grouped updates

To reduce PR noise, related packages are grouped into a single PR:

- **GitHub Actions** — all action version bumps together.
- **Camunda stack** — `camunda/zeebe`, `camunda/operate`, `camunda/tasklist` must
  stay on the same 8.x line, so they bump atomically.
- **gRPC and Protobuf** — `io.grpc:*` + `com.google.protobuf:*` move together.
- **Resilience4j** — all `io.github.resilience4j:*` modules together.
- **Spring Kafka** — `org.springframework.kafka:*` together.
- **Hardhat toolchain** — `hardhat`, `@nomicfoundation/*`, `ethers`, `chai`,
  `mocha`, `solhint` together.
- **Python dev tooling** — `pep621` dev dependencies together.

## CI quality gates

Every Renovate PR triggers the existing `CI` workflow (`verify`, `end-to-end`,
`container`): Gradle tests, Solidity compile/test/lint, `npm audit`, Trivy
filesystem + image scans, and gitleaks secret scanning. Branch protection
requires these checks, so no dependency update merges red.

## Maintenance guidelines

- **Review the Dependency Dashboard** weekly — approve major updates
  deliberately; read upstream release notes first.
- **Camunda images** must remain version-aligned; never merge a partial bump —
  that is why they are grouped.
- **Do not hand-edit grouped versions** in a way that splits the group (e.g. bump
  `camunda/zeebe` alone); the grouping rule will fight you on the next run.
- **Tuning:** adjust grouping or schedules in `renovate.json` and validate with
  `npx renovate-config-validator renovate.json` before pushing.
- **Audit trail:** all Renovate activity is visible in PR history, the Dependency
  Dashboard issue, and the `renovate` git author on commits.

## One-time setup (GitHub App)

Renovate runs as the hosted GitHub App — no workflow or token is committed here:

1. Install the **Renovate** app from GitHub Marketplace on this repository
   (or enable it in an organization-wide self-hosted runner).
2. Authorize repository access. Renovate picks up `renovate.json` on its first run.
3. Ensure branch protection on `master` requires the `verify`, `end-to-end`, and
   `container` checks so quality gates apply to bot PRs like any other PR.
