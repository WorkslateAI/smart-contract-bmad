#!/bin/sh
# Creates throwaway TLS material for the local Compose stack. The CA, server
# certificate, stores, and random store password are local-development artifacts
# only; production deployments must continue to mount externally managed secrets.
set -eu

TLS_DIR=${TLS_DIR:-/tls}
SERVER_STORE="$TLS_DIR/server-keystore.p12"
TRUST_STORE="$TLS_DIR/client-truststore.p12"
PASSWORD_FILE="$TLS_DIR/store-password"

if [ -f "$SERVER_STORE" ] && [ -f "$TRUST_STORE" ] && [ -f "$PASSWORD_FILE" ]; then
  exit 0
fi

CA_KEY="$TLS_DIR/ca.key"
CA_CERT="$TLS_DIR/ca.crt"
SERVER_KEY="$TLS_DIR/server.key"
SERVER_CSR="$TLS_DIR/server.csr"
SERVER_CERT="$TLS_DIR/server.crt"
SERVER_EXT="$TLS_DIR/server-ext.cnf"
CLIENT_KEY="$TLS_DIR/client.key"
CLIENT_CSR="$TLS_DIR/client.csr"
CLIENT_CERT="$TLS_DIR/client.crt"
CLIENT_EXT="$TLS_DIR/client-ext.cnf"
CLIENT_STORE="$TLS_DIR/client-keystore.p12"

rm -f "$SERVER_STORE" "$TRUST_STORE" "$PASSWORD_FILE" \
  "$CA_KEY" "$CA_CERT" "$SERVER_KEY" "$SERVER_CSR" "$SERVER_CERT" "$SERVER_EXT" \
  "$CLIENT_KEY" "$CLIENT_CSR" "$CLIENT_CERT" "$CLIENT_EXT" "$CLIENT_STORE" \
  "$TLS_DIR/ca.srl"

password="$(openssl rand -hex 32)"
export DEV_TLS_PASSWORD="$password"

openssl genrsa -out "$CA_KEY" 4096 2>/dev/null
openssl req -x509 -new -nodes \
  -key "$CA_KEY" \
  -sha256 \
  -days 3650 \
  -subj "/CN=Workslate Local Development CA" \
  -addext "basicConstraints=critical,CA:TRUE" \
  -addext "keyUsage=critical,keyCertSign,cRLSign" \
  -out "$CA_CERT"

openssl genrsa -out "$SERVER_KEY" 2048 2>/dev/null
openssl req -new \
  -key "$SERVER_KEY" \
  -subj "/CN=workslate.ai" \
  -out "$SERVER_CSR"

cat >"$SERVER_EXT" <<'EOF'
[server_ext]
basicConstraints=critical,CA:FALSE
keyUsage=critical,digitalSignature,keyEncipherment
extendedKeyUsage=serverAuth
subjectAltName=DNS:workslate.ai,DNS:ai.workslate,IP:127.0.0.1
EOF

openssl x509 -req \
  -in "$SERVER_CSR" \
  -CA "$CA_CERT" \
  -CAkey "$CA_KEY" \
  -CAcreateserial \
  -days 825 \
  -sha256 \
  -extfile "$SERVER_EXT" \
  -extensions server_ext \
  -out "$SERVER_CERT" 2>/dev/null

openssl pkcs12 -export \
  -inkey "$SERVER_KEY" \
  -in "$SERVER_CERT" \
  -certfile "$CA_CERT" \
  -name "workslate-server" \
  -out "$SERVER_STORE" \
  -passout env:DEV_TLS_PASSWORD

keytool -importcert -noprompt \
  -alias "workslate-root-ca" \
  -file "$CA_CERT" \
  -keystore "$TRUST_STORE" \
  -storetype PKCS12 \
  -storepass:env DEV_TLS_PASSWORD

# Client certificate signed by the same dev CA so mutual-TLS probes and
# integration clients can authenticate against the app (client-auth=want).
openssl genrsa -out "$CLIENT_KEY" 2048 2>/dev/null
openssl req -new \
  -key "$CLIENT_KEY" \
  -subj "/CN=workslate-local-client" \
  -out "$CLIENT_CSR"

cat >"$CLIENT_EXT" <<'EOF'
[client_ext]
basicConstraints=critical,CA:FALSE
keyUsage=critical,digitalSignature
extendedKeyUsage=clientAuth
EOF

openssl x509 -req \
  -in "$CLIENT_CSR" \
  -CA "$CA_CERT" \
  -CAkey "$CA_KEY" \
  -CAcreateserial \
  -days 825 \
  -sha256 \
  -extfile "$CLIENT_EXT" \
  -extensions client_ext \
  -out "$CLIENT_CERT" 2>/dev/null

openssl pkcs12 -export \
  -inkey "$CLIENT_KEY" \
  -in "$CLIENT_CERT" \
  -certfile "$CA_CERT" \
  -name "workslate-client" \
  -out "$CLIENT_STORE" \
  -passout env:DEV_TLS_PASSWORD

printf '%s' "$password" >"$PASSWORD_FILE"
chmod 0644 "$SERVER_STORE" "$TRUST_STORE" "$PASSWORD_FILE" \
  "$CLIENT_STORE" "$CLIENT_CERT" "$CLIENT_KEY" "$CA_CERT"

rm -f "$CA_KEY" "$SERVER_KEY" "$SERVER_CSR" "$SERVER_CERT" "$SERVER_EXT" \
  "$CLIENT_CSR" "$CLIENT_EXT" "$TLS_DIR/ca.srl"
unset DEV_TLS_PASSWORD
