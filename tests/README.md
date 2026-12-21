# Test organization

Tests are maintained with their owning Gradle module under
`modules/<module>/src/test/`; do not duplicate module tests in this directory.
The Solidity suite is under `modules/solidity-contract/src/test/`.

## Layers and commands

Run from the repository root:

| Layer | Command | Requirements |
|---|---|---|
| Java unit and application configuration | `.\gradlew.bat test` (Windows) or `./gradlew test` | JDK 25; no external services |
| Adapter and messaging integration | `.\gradlew.bat integrationTest` or `./gradlew integrationTest` | JDK 25; in-process JSON-RPC endpoint and embedded Kafka |
| REST API validation | `.\gradlew.bat apiTest` or `./gradlew apiTest` | JDK 25; no external services |
| Contract compile, tests, and static checks | `npm ci && npm run contracts:compile && npm run contracts:test && npm run contracts:lint` | Node.js 22; internet access on first compiler download |
| Camunda workflow execution | `.\gradlew.bat :modules:process-workers:camundaProcessTest` or `./gradlew :modules:process-workers:camundaProcessTest` | JDK 25; Camunda 8 reachable at `http://localhost:8080` (REST) and `localhost:26500` (gRPC) |
| End-to-end stack smoke | `bash tests/e2e-smoke.sh` | Docker Compose, Node.js 22/npm, Bash, and curl; builds the sample contract and starts MongoDB, single-node KRaft Kafka (no ZooKeeper), Anvil, and the app. |
| End-to-end Camunda workflow smoke | `bash tests/e2e-workflow.sh` | Docker Compose, Node.js, Bash, and curl; starts the full stack with the unified `orchestration` service (camunda/camunda 8.10.13: Zeebe + Operate + Tasklist, H2 secondary storage) plus `connectors`, and validates deployment, execution, and persistence through the Camunda v2 REST API. |

`.\gradlew.bat check` / `./gradlew check` runs the default Gradle verification tasks. The end-to-end script uses its own Compose project and removes its containers and volumes on exit. The normal local Compose stack keeps its named volumes; use `docker compose -f deployment/docker-compose.yaml down -v` only when intentionally deleting volumes used by that stack. ZooKeeper-era volumes are unreferenced and are not migrated or automatically removed.

For the Epic 01 security boundary, run `.\gradlew.bat :modules:contracts:test :modules:contracts:apiTest :modules:contracts:integrationTest --no-daemon` (or the equivalent `./gradlew` command), all three contract commands above, and `bash tests/e2e-smoke.sh`. The smoke test checks the complete CSP header and local fail-closed behavior.

Full business-flow API tests, reorg/chaos tests, and contract fuzz/invariant tests have not been implemented by this foundation and are not implied by these commands.
