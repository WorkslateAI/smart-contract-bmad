#!/usr/bin/env bash
# Validates the containerized Camunda 8.9 workflow stack (Epic 9, Story 9.9):
# image build, compose config, service startup, health checks, app-to-orchestration
# connectivity, workflow deployment, workflow execution, and persistence
# across container recreation. Uses its own Compose project and removes
# containers and volumes on exit.
#
# The stack uses the unified `orchestration` service (Zeebe + Operate +
# Tasklist in one camunda/camunda container, H2 secondary storage) plus the
# `connectors` bundle. There are no separate zeebe/operate/tasklist services.
set -euo pipefail

compose=(docker compose -p "smart-contract-workflow-${BASHPID:-$$}-${RANDOM}" -f deployment/docker-compose.yaml)
export APP_HOST_PORT="${APP_HOST_PORT:-3443}"
export KEYCLOAK_HOST_PORT="${KEYCLOAK_HOST_PORT:-37090}"
export MONGODB_HOST_PORT="${MONGODB_HOST_PORT:-38017}"
export KAFKA_HOST_PORT="${KAFKA_HOST_PORT:-39092}"
export KAFKA_UI_HOST_PORT="${KAFKA_UI_HOST_PORT:-38084}"
export ANVIL_HOST_PORT="${ANVIL_HOST_PORT:-38545}"
export ZEEBE_GATEWAY_HOST_PORT="${ZEEBE_GATEWAY_HOST_PORT:-36500}"
export ZEEBE_REST_HOST_PORT="${ZEEBE_REST_HOST_PORT:-38088}"
export ZEEBE_MONITORING_HOST_PORT="${ZEEBE_MONITORING_HOST_PORT:-39600}"
export CONNECTORS_HOST_PORT="${CONNECTORS_HOST_PORT:-38086}"

zeebe_rest="http://127.0.0.1:${ZEEBE_REST_HOST_PORT}"

cleanup() {
  "${compose[@]}" down --volumes --remove-orphans
}
trap cleanup EXIT

fail() {
  echo "e2e-workflow: $*" >&2
  "${compose[@]}" ps || true
  exit 1
}

# Docker Compose configuration must validate.
"${compose[@]}" config --quiet

services="$("${compose[@]}" config --services)"
for expected in orchestration connectors app; do
  grep -Fxq "$expected" <<<"$services" || fail "expected service '$expected' missing from compose config"
done
# The split Camunda services must not reappear: the unified container replaces them.
for unexpected in zeebe operate tasklist; do
  if grep -Fxq "$unexpected" <<<"$services"; then
    fail "legacy split service '$unexpected' present; expected unified orchestration service"
  fi
done

# No hardcoded container IPs: config must not contain literal IPv4 addresses
# in service endpoints.
if "${compose[@]}" config | grep -Eq '([0-9]{1,3}\.){3}[0-9]{1,3}' ; then
  # 127.0.0.1 loopback bindings are allowed; anything else is a hardcoded IP.
  if "${compose[@]}" config | grep -E '([0-9]{1,3}\.){3}[0-9]{1,3}' | grep -v '127\.0\.0\.1' | grep -v '0\.0\.0\.0' | grep -qv '255\.255'; then
    fail "compose config contains a hardcoded non-loopback IP address"
  fi
fi

"${compose[@]}" up --build -d

wait_http() {
  local url="$1" name="$2" attempts="$3"
  for attempt in $(seq 1 "$attempts"); do
    if curl --fail --silent "$url" >/dev/null; then
      return 0
    fi
    sleep 5
  done
  "${compose[@]}" logs --no-color "$name" || true
  fail "$name did not become ready at $url"
}

# The app serves HTTPS with client-auth=need: even actuator endpoints require
# a client certificate. Probe with the Workslate-PKI client material and
# verify the server certificate against the root CA (127.0.0.1 is a SAN).
app_curl=(curl --cacert Workslate-PKI/ca/root-ca.crt
  --cert Workslate-PKI/certificates/client/client.crt
  --key Workslate-PKI/certificates/client/client.key)
wait_https() {
  local url="$1" name="$2" attempts="$3"
  for attempt in $(seq 1 "$attempts"); do
    if "${app_curl[@]}" --fail --silent "$url" >/dev/null; then
      return 0
    fi
    sleep 5
  done
  "${compose[@]}" logs --no-color "$name" || true
  fail "$name did not become ready at $url"
}

# Health checks verified: orchestration topology, app readiness, connectors readiness.
wait_http "${zeebe_rest}/v2/topology" orchestration 60
wait_https "https://127.0.0.1:${APP_HOST_PORT}/actuator/health/readiness" app 90
wait_http "http://127.0.0.1:${CONNECTORS_HOST_PORT}/actuator/health/readiness" connectors 60

# Application-to-orchestration connectivity: the app container must resolve the
# orchestration service by name, and the monitoring endpoint must be reachable
# inside the compose network (the same service the Camunda client targets via
# CAMUNDA_GRPC_ADDRESS/CAMUNDA_REST_ADDRESS).
"${compose[@]}" exec -T app sh -c 'wget -q -O - http://orchestration:9600/actuator/health >/dev/null' \
  || fail "app container cannot reach orchestration:9600"

# Workflow deployment: deploy the smoke process through the v2 REST API.
deploy_response="$(curl --fail --silent --show-error \
  -F "resources=@tests/bpmn/workflow-smoke.bpmn" \
  "${zeebe_rest}/v2/deployments")" || fail "process deployment request failed"
process_key="$(node -e 'const r=JSON.parse(process.argv[1]);const d=(r.deployments||[]).find(x=>x.processDefinition);if(!d)process.exit(1);console.log(d.processDefinition.processDefinitionKey)' "$deploy_response")"
[[ -n "$process_key" ]] || fail "deployment response missing processDefinitionKey"

# Workflow execution: create an instance and wait for it to complete.
instance_response="$(curl --fail --silent --show-error \
  -H 'Content-Type: application/json' \
  -d "{\"processDefinitionKey\":\"${process_key}\"}" \
  "${zeebe_rest}/v2/process-instances")" || fail "process instance creation failed"
instance_key="$(node -e 'const r=JSON.parse(process.argv[1]);if(!r.processInstanceKey)process.exit(1);console.log(r.processInstanceKey)' "$instance_response")"
[[ -n "$instance_key" ]] || fail "instance response missing processInstanceKey"

completed=""
for attempt in $(seq 1 30); do
  search="$(curl --fail --silent -H 'Content-Type: application/json' \
    -d "{\"filter\":{\"processInstanceKey\":\"${instance_key}\"}}" \
    "${zeebe_rest}/v2/process-instances/search" || true)"
  state="$(node -e 'const r=JSON.parse(process.argv[1]);const i=(r.items||[])[0];console.log(i?i.state:"")' "$search" 2>/dev/null || true)"
  if [[ "$state" == "COMPLETED" ]]; then
    completed=1
    break
  fi
  sleep 2
done
[[ -n "$completed" ]] || fail "process instance did not reach COMPLETED state (last state: ${state:-unknown})"

# Persistence: recreate the orchestration container; the named volumes must
# retain the deployed process definition.
"${compose[@]}" stop orchestration
"${compose[@]}" rm -f orchestration
"${compose[@]}" up -d orchestration
wait_http "${zeebe_rest}/v2/topology" orchestration 60

definitions="$(curl --fail --silent -H 'Content-Type: application/json' \
  -d '{"filter":{"processDefinitionId":"workflow-smoke"}}' \
  "${zeebe_rest}/v2/process-definitions/search")" || fail "process-definition search failed after recreate"
node -e 'const r=JSON.parse(process.argv[1]);if(!(r.items||[]).length)process.exit(1)' "$definitions" \
  || fail "deployed process definition missing after orchestration container recreation"

echo "e2e-workflow: all checks passed"
