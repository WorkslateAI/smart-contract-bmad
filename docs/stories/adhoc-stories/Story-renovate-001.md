## Story: Integrate Renovate Bot for Automated Dependency Management
Story ID: STORY-RENOVATE-001
Epic: Automated Dependency Management and Code Quality
Title: Integrate Renovate Bot with GitHub Repository
User Story
As a development team,
I want to integrate Renovate Bot with my GitHub repository,
so that dependencies are automatically monitored and updated through pull requests, improving code quality, security, and maintainability.
Story Description
Configure Renovate Bot to scan the repository for outdated dependencies, identify available updates, and create automated pull requests.

Renovate must support dependency updates for Gradle, Docker, Docker Compose, and GitHub Actions while ensuring updates are validated through existing CI/CD pipelines before merging.
Acceptance Criteria
1. Renovate Bot is installed and authorized to access the GitHub repository.
2. A renovate.json configuration file is created at the repository root.
3. Renovate automatically detects dependencies from:
   - Gradle build files (`build.gradle`, `build.gradle.kts`, `gradle/libs.versions.toml`)
   - Dockerfiles
   - Docker Compose files
   - GitHub Actions workflows
4. Renovate creates pull requests for available dependency updates.
5. Dependencies are grouped logically to reduce unnecessary pull requests.
6. Major version updates require manual review.
7. Minor and patch updates follow configured automerge policies.
8. All Renovate pull requests trigger existing CI/CD quality gates.
9. Vulnerable or deprecated dependencies are identified and reported.
10. Renovate execution and pull-request activity are auditable through GitHub.
Technical Implementation
Create the following configuration file:

renovate.json
{
  "$schema": "https://docs.renovatebot.com/renovate-schema.json",
  "extends": [
    "config:recommended"
  ],
  "dependencyDashboard": true,
  "prTitle": "chore(deps): update dependencies",
  "prBody": "This pull request updates the project's dependencies to their latest versions.",
  "labels": [
    "dependencies",
    "automated"
  ],
  "schedule": [ 
    "before 6am on monday"
  ],
  "packageRules": [
    {
      "matchUpdateTypes": [
        "patch",
        "minor"
      ],
      "automerge": false
    },
    {
      "matchUpdateTypes": [
        "major"
      ],
      "dependencyDashboardApproval": true
    }
  ]
}

Definition of Done
- Renovate is successfully integrated with the GitHub repository.
- Dependency detection is verified for supported package managers.
- Automated dependency PRs are generated successfully.
- CI/CD quality gates execute against dependency updates.
- Security and code quality checks pass.
- Documentation is updated with Renovate configuration and maintenance guidelines.

## Dev Agent Record

### Status
Ready for Review

### Completed
- Created `renovate.json` at repository root (AC 2), including the
  `prTitle`/`prBody` from the Technical Implementation spec.
- Configuration covers all dependency managers present in this repo (AC 3):
  Gradle build files + version catalog (`build.gradle`, `build.gradle.kts`,
  `gradle/libs.versions.toml`), Gradle wrapper
  (`gradle/wrapper/gradle-wrapper.properties`), npm (`package.json`),
  Dockerfile (`deployment/Dockerfile`),
  Docker Compose (`deployment/docker-compose.yaml`),
  GitHub Actions (`.github/workflows/ci.yml`), and
  Python PEP 621 (`mcp-server/pyproject.toml`).
  Renovate auto-detects every manager — no `enabledManagers` list needed.
- Logical grouping rules added (AC 5): GitHub Actions, Camunda stack
  (zeebe/operate/tasklist bump atomically), gRPC+Protobuf, Resilience4j,
  Spring Kafka, Hardhat toolchain, Python dev tooling.
- Major updates require Dependency Dashboard approval; Gradle wrapper updates
  too (AC 6). Minor/patch PRs open on schedule with manual merge (AC 7).
- `osvVulnerabilityAlerts` enabled; vulnerability PRs run off-schedule with a
  `security` label (AC 9).
- All bot PRs trigger the existing CI workflow quality gates on
  `pull_request` (AC 8); activity is auditable via PR history + Dependency
  Dashboard issue (AC 10).
- Documentation added: `docs/dependency-management.md`, linked from README
  documentation map and §13 Security & Operations (DoD).
- `renovate.json` validated as well-formed JSON.

### Further steps (manual — cannot be committed to the repo)
1. **Install the Renovate GitHub App** on this repository and grant it access
   (AC 1). Use the hosted app from GitHub Marketplace, or a self-hosted
   Renovate runner if org policy requires.
2. **Confirm branch protection** on `master` requires the `verify`,
   `end-to-end`, and `container` checks so Renovate PRs cannot merge red.
3. **Validate config on the first run** — check that the Dependency Dashboard
   issue appears and lists all managers documented in
   `docs/dependency-management.md` (gradle, gradle-wrapper, npm, dockerfile,
   docker-compose, github-actions, pep621).
4. **Review the first batch of PRs** — confirm grouping works as intended
   (Camunda images bump together, Hardhat toolchain in one PR, etc.) and that
   major updates wait for dashboard approval.
5. **Tune if needed** — adjust groups/schedules in `renovate.json`; validate
   changes locally with `npx renovate-config-validator renovate.json`
   before pushing.

### File List
- `renovate.json` (new)
- `docs/dependency-management.md` (new)
- `README.md` (modified — doc links)
- `docs/stories/adhoc-stories/Story-renovate-001.md` (modified — this record)
