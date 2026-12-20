#!/usr/bin/env bash
set -euo pipefail

mongosh "mongodb://mongodb:27017/admin" --quiet --eval '
try {
  rs.status();
} catch (error) {
  // Advertise host.docker.internal so drivers outside the compose network
  // (e.g. mongosh/clients on the Windows host via localhost:27017) can follow
  // the replica-set redirect; containers resolve it via the host-gateway entry.
  rs.initiate({
    _id: "rs0",
    members: [{ _id: 0, host: process.env.MONGODB_REPLICA_SET_HOST || "host.docker.internal:27017" }]
  });
}'

for attempt in $(seq 1 60); do
  if mongosh "mongodb://mongodb:27017/admin" --quiet --eval 'quit(rs.status().myState === 1 ? 0 : 1)' >/dev/null 2>&1; then
    exit 0
  fi
  sleep 1
done

echo "MongoDB replica set did not become primary within 60 seconds" >&2
exit 1
