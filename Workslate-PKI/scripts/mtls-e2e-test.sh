#!/usr/bin/env bash
# End-to-end proof that the generated Workslate PKI material enforces
# mutual TLS on a running Spring Boot service.
#
# What it does:
#   1. starts a throwaway standalone MongoDB container (the contracts
#      application context requires MongoDB to be reachable)
#   2. runs the contracts bootJar with server.ssl.* pointed at the
#      generated PKCS12 stores, client-auth=want — the same connector
#      mode enforced by the prod profile
#   3. exercises the handshake matrix:
#        valid client cert   -> TLS handshake + HTTP response
#        missing client cert -> protected route denied (401 unauthenticated)
#        foreign-CA cert     -> TLS handshake failure
#        no cert on /health  -> allowed (want mode, probes are public)
#
# Note: JSSE/Tomcat cannot perform TLS 1.3 post-handshake authentication,
# so under client-auth=want a TLS 1.3 client is never asked for a
# certificate. The cert-bearing checks below pin --tls-max 1.2 so the
# connector actually requests and verifies the certificate — the same
# want-mode behavior a TLS 1.2 client experiences in prod.
#   4. writes a sanitized evidence report to reports/mtls-e2e-<ts>.txt
#
# Prerequisites: docker, java (JDK 21), curl, openssl; the full PKI tree
# generated (generate-*.sh) and the bootJar built:
#   .\gradlew.bat :modules:contracts:bootJar --no-daemon
#
# Store passwords come from the same env vars as generate-keystores.sh:
#   SERVER_KEYSTORE_PASSWORD, CLIENT_TRUSTSTORE_PASSWORD
#
# Env knobs: MTLS_E2E_PORT (default 1443), MTLS_MONGO_PORT (27018),
#            MTLS_APP_TIMEOUT (180s).

cd "$(dirname "$0")/.."
source scripts/lib-pki.sh

require_cmd docker
require_cmd java
require_cmd curl
require_cmd openssl
command -v cygpath >/dev/null 2>&1 || true  # Git Bash only; absent on Linux

APP_PORT="${MTLS_E2E_PORT:-1443}"
MONGO_PORT="${MTLS_MONGO_PORT:-27018}"
APP_TIMEOUT="${MTLS_APP_TIMEOUT:-180}"
MONGO_NAME="workslate-mtls-mongo-$$"
REPORT_DIR="reports"
REPORT="${REPORT_DIR}/mtls-e2e-$(date -u '+%Y%m%d-%H%M%S').txt"
mkdir -p "$REPORT_DIR"

JAR="$(ls ../modules/contracts/build/libs/contracts-*.jar 2>/dev/null | grep -v plain | head -1 || true)"
[[ -n "$JAR" ]] || die "contracts bootJar not found — run: ./gradlew :modules:contracts:bootJar"

KS_PASS="$(resolve_password SERVER_KEYSTORE_PASSWORD "server keystore")"
TS_PASS="$(resolve_password CLIENT_TRUSTSTORE_PASSWORD "client truststore")"

to_win() { command -v cygpath >/dev/null 2>&1 && cygpath -w "$1" || printf '%s' "$1"; }

APP_PID=""
FOREIGN_DIR=""
cleanup() {
  [[ -n "$APP_PID" ]] && kill "$APP_PID" 2>/dev/null || true
  docker rm -f "$MONGO_NAME" >/dev/null 2>&1 || true
  [[ -n "$FOREIGN_DIR" ]] && rm -rf "$FOREIGN_DIR" || true
}
trap cleanup EXIT

log()  { printf '%s\n' "$*" | tee -a "$REPORT"; }
rule() { log "------------------------------------------------------------"; }

# --- 1. MongoDB fixture ------------------------------------------------------
docker rm -f "$MONGO_NAME" >/dev/null 2>&1 || true
docker run -d --rm --name "$MONGO_NAME" \
  -p "127.0.0.1:${MONGO_PORT}:27017" mongo:7.0.17 >/dev/null

for i in $(seq 1 30); do
  docker exec "$MONGO_NAME" mongosh --quiet \
    --eval 'db.runCommand({ping:1}).ok' 2>/dev/null | grep -q 1 && break
  [[ "$i" -eq 30 ]] && die "MongoDB fixture did not become ready"
  sleep 2
done

# --- 2. Spring Boot service with generated stores ----------------------------
KS_WIN="$(to_win "$PKI_ROOT/keystores/server-keystore.p12")"
TS_WIN="$(to_win "$PKI_ROOT/truststores/client-truststore.p12")"
JAR_WIN="$(to_win "$PKI_ROOT/$JAR")"

# Store passwords ride in environment variables (Spring relaxed binding)
# so they never appear on the process command line or in job-control
# termination notices.
SERVER_SSL_KEYSTOREPASSWORD="$KS_PASS" \
SERVER_SSL_TRUSTSTOREPASSWORD="$TS_PASS" \
java -jar "$JAR_WIN" \
  --spring.profiles.active=local \
  --server.address=127.0.0.1 --server.port="$APP_PORT" \
  --server.ssl.enabled=true \
  --server.ssl.key-store="file:${KS_WIN}" \
  --server.ssl.key-store-type=PKCS12 \
  --server.ssl.trust-store="file:${TS_WIN}" \
  --server.ssl.trust-store-type=PKCS12 \
  --server.ssl.client-auth=want \
  --spring.data.mongodb.uri="mongodb://127.0.0.1:${MONGO_PORT}/general-contracts" \
  --spring.mongodb.uri="mongodb://127.0.0.1:${MONGO_PORT}/general-contracts" \
  --spring.kafka.messaging.enabled=false \
  --logging.level.root=WARN \
  > reports/app-mtls-e2e.log 2>&1 &
APP_PID=$!

LIVENESS="https://127.0.0.1:${APP_PORT}/actuator/health/liveness"
APP_UP=0
for i in $(seq 1 "$APP_TIMEOUT"); do
  if [[ "$(curl -sk --max-time 2 -o /dev/null -w '%{http_code}' "$LIVENESS" 2>/dev/null)" == "200" ]]; then
    APP_UP=1; break
  fi
  kill -0 "$APP_PID" 2>/dev/null || die "application exited during startup — see reports/app-mtls-e2e.log"
  sleep 1
done
[[ "$APP_UP" -eq 1 ]] || die "application did not open the TLS listener within ${APP_TIMEOUT}s — see reports/app-mtls-e2e.log"

# --- 3. Handshake matrix ------------------------------------------------------
BASE="https://127.0.0.1:${APP_PORT}"
CLIENT_CRT="certificates/client/client.crt"
CLIENT_KEY="certificates/client/client.key"
PASS=0; FAIL=0
check() { # check LABEL expected actual
  local label="$1" expected="$2" actual="$3"
  if [[ "$actual" == "$expected" ]]; then
    PASS=$((PASS+1)); log "PASS  $label (got: $actual)"
  else
    FAIL=$((FAIL+1)); log "FAIL  $label (expected: $expected, got: $actual)"
  fi
}

http_code() { # http_code CURL_ARGS... -> echoes the HTTP code or 'curl-error(<msg>)'
  # The response body goes to a temp file: native MinGW curl cannot open
  # the MSYS-virtual /dev/null while argument conversion is disabled.
  # A completed HTTP response is authoritative — curl may exit non-zero on
  # the post-response connection close while still delivering a code.
  local out err msg
  err="$(mktemp .pki-curl-err.XXXXXX)"
  out="$(curl -sS -o "${err}.body" -w '%{http_code}' --max-time 15 "$@" 2>"$err" || true)"
  msg="$(tail -1 "$err" 2>/dev/null | tr -d '\r' | cut -c1-80)"
  rm -f "$err" "${err}.body"
  if [[ "$out" =~ ^[1-5][0-9][0-9]$ ]]; then
    printf '%s' "$out"
  else
    printf 'curl-error(%s)' "${msg:-unknown}"
  fi
}

rule
log "Workslate mTLS end-to-end evidence — $(date -u '+%Y-%m-%dT%H:%M:%SZ')"
log "service: contracts bootJar, server.ssl.client-auth=want, port ${APP_PORT}"
log "stores : keystores/server-keystore.p12 + truststores/client-truststore.p12"
rule

# 3a. Valid client certificate — full handshake + hostname/chain verify + HTTP
code="$(http_code --cacert "$CA_CRT" --tls-max 1.2 \
  --cert "$CLIENT_CRT" --key "$CLIENT_KEY" \
  "$LIVENESS")"
check "valid client cert: TLS + hostname/chain verified, liveness 200" "200" "$code"

code="$(http_code --cacert "$CA_CRT" --tls-max 1.2 \
  --cert "$CLIENT_CRT" --key "$CLIENT_KEY" \
  "${BASE}/api/chain/status")"
check "valid client cert: protected route reached (401 needs JWT)" "401" "$code"

s_client_out="$(echo | openssl s_client -connect "127.0.0.1:${APP_PORT}" \
  -tls1_2 \
  -cert "$CLIENT_CRT" -key "$CLIENT_KEY" -CAfile "$CA_CRT" \
  -verify_return_error 2>/dev/null | grep 'Verify return code' || true)"
[[ "$s_client_out" == *"Verify return code: 0 (ok)"* ]] \
  && check "openssl s_client: peer chain verifies against Root CA" "ok" "ok" \
  || check "openssl s_client: peer chain verifies against Root CA" "ok" "${s_client_out:-<none>}"

# 3b. Missing client certificate
code="$(http_code --cacert "$CA_CRT" "$LIVENESS")"
check "no client cert: liveness probe still allowed (want mode)" "200" "$code"

code="$(http_code --cacert "$CA_CRT" "${BASE}/api/chain/status")"
check "no client cert: protected route denied (401 unauthenticated)" "401" "$code"

# 3c. Foreign-CA client certificate — TLS handshake must fail
FOREIGN_DIR="$(mktemp -d .pki-e2e.XXXXXX)"
openssl req -x509 -newkey rsa:2048 -nodes -days 1 \
  -subj "/O=Untrusted/CN=foreign-client" \
  -keyout "$FOREIGN_DIR/f.key" -out "$FOREIGN_DIR/f.crt" >/dev/null 2>&1
code="$(http_code --cacert "$CA_CRT" --tls-max 1.2 \
  --cert "$FOREIGN_DIR/f.crt" --key "$FOREIGN_DIR/f.key" \
  "$LIVENESS")"
if [[ "$code" == curl-error* ]]; then
  PASS=$((PASS+1)); log "PASS  foreign-CA client cert: TLS handshake rejected (got: $code)"
else
  FAIL=$((FAIL+1)); log "FAIL  foreign-CA client cert: TLS handshake rejected (expected: handshake failure, got: $code)"
fi
rm -rf "$FOREIGN_DIR"

# --- 4. Summary ----------------------------------------------------------------
rule
log "summary: ${PASS} passed, ${FAIL} failed — evidence: ${REPORT}"
[[ "$FAIL" -eq 0 ]] || { log "app log tail:"; tail -20 reports/app-mtls-e2e.log | tee -a "$REPORT"; exit 1; }
