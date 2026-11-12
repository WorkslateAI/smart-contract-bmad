#!/usr/bin/env bash
set -uo pipefail

compose=(docker compose -p e2e-debug -f deployment/docker-compose.yml)

echo "=== TOPICS ==="
"${compose[@]}" exec -T kafka kafka-topics --bootstrap-server kafka:29092 --list | sort

echo "=== COLLECTIONS ==="
"${compose[@]}" exec -T mongodb mongosh --quiet "mongodb://mongodb:27017/general-contracts?replicaSet=rs0" --eval \
  'print(db.getCollectionNames().join(","))'

echo "=== 401 CHECK ==="
curl --silent --show-error --write-out '\n%{http_code}' \
  "http://127.0.0.1:28443/api/chain/status" || true
echo

echo "=== CSP CHECK ==="
curl --silent --show-error --dump-header - --output /dev/null \
  "http://127.0.0.1:28443/actuator/health" | grep -i "content-security-policy" || echo "NO CSP HEADER"
