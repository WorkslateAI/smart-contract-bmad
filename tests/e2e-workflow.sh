#!/usr/bin/env bash
# Validates the containerized Camunda 8.9.18 workflow stack (Epic 9, Story 9.9):
# image build, compose config, service startup, health checks, app-to-Zeebe
# connectivity, workflow deployment, workflow execution, and persistence
# across container recreation. Uses its own Compose project and removes
# containers and volumes on exit.
set -euo pipefail

compose=(docker compose -p "smart-contract-workflow-${BASHPID:-$$}-${RANDOM}" --profile workflow -f deployment/docker-compose.yaml)
export APP_HOST_PORT="${APP_HOST_PORT:-3443}"
export KEYCLOAK_HOST_PORT="${KEYCLOAK_HOST_PORT:-37090}"
export MONGODB_HOST_PORT="${MONGODB_HOST_PORT:-38017}"
export KAFKA_HOST_PORT="${KAFKA_HOST_PORT:-39092}"
export KAFKA_UI_HOST_PORT="${KAFKA_UI_HOST_PORT:-38084}"
export ANVIL_HOST_PORT="${ANVIL_HOST_PORT:-38545}"
export ELASTICSEARCH_HOST_PORT="${ELASTICSEARCH_HOST_PORT:-39200}"
export ZEEBE_GATEWAY_HOST_PORT="${ZEEBE_GATEWAY_HOST_PORT:-36500}"
export ZEEBE_REST_HOST_PORT="${ZEEBE_REST_HOST_PORT:-38088}"
export ZEEBE_MONITORING_HOST_PORT="${ZEEBE_MONITORING_HOST_PORT:-39600}"
export OPERATE_HOST_PORT="${OPERATE_HOST_PORT:-38081}"
export TASKLIST_HOST_PORT="${TASKLIST_HOST_PORT:-38082}"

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

# Docker Compose configuration must validate (all services incl. profile).
"${compose[@]}" config --quiet

services="$("${compose[@]}" config --services)"
for expected in zeebe operate tasklist elasticsearch app; do
  grep -Fxq "$expected" <<<"$services" || fail "expected service '$expected' missing from compose config"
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

# Health checks verified: Zeebe topology, app readiness, Operate, Tasklist.
wait_http "${zeebe_rest}/v2/topology" zeebe 60
wait_http "http://127.0.0.1:${APP_HOST_PORT}/actuator/health/readiness" app 90
wait_http "http://127.0.0.1:${OPERATE_HOST_PORT}/actuator/health/readiness" operate 60
wait_http "http://127.0.0.1:${TASKLIST_HOST_PORT}/actuator/health/readiness" tasklist 60

# Application-to-Zeebe connectivity: the app container must resolve Zeebe by
# service name, and the gateway topology must be reachable over REST (the same
# endpoint the Camunda client uses for CAMUNDA_REST_ADDRESS).
"${compose[@]}" exec -T app sh -c 'wget -q -O - http://zeebe:9600/ready >/dev/null' \
  || fail "app container cannot reach zeebe:9600"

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

# Persistence: recreate the Zeebe container; the named volume must retain the
# deployed process definition.
"${compose[@]}" stop zeebe
"${compose[@]}" rm -f zeebe
"${compose[@]}" up -d zeebe
wait_http "${zeebe_rest}/v2/topology" zeebe 60

definitions="$(curl --fail --silent -H 'Content-Type: application/json' \
  -d '{"filter":{"processDefinitionId":"workflow-smoke"}}' \
  "${zeebe_rest}/v2/process-definitions/search")" || fail "process-definition search failed after recreate"
node -e 'const r=JSON.parse(process.argv[1]);if(!(r.items||[]).length)process.exit(1)' "$definitions" \
  || fail "deployed process definition missing after Zeebe container recreation"

echo "e2e-workflow: all checks passed"
