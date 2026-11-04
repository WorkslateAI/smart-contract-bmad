#!/usr/bin/env bash
# Generates the server private key + CSR and signs it with the Root CA:
#   certificates/server/server.key — RSA 2048-bit private key (mode 0600)
#   certificates/server/server.csr — PKCS#10 CSR (requests SAN profile)
#   certificates/server/server.crt — leaf signed by ca/root-ca.crt (SHA-256,
#                                    serverAuth EKU, CA:FALSE, @alt_names SANs)
#
# SERVER_CERT_DAYS (default 825) controls the leaf lifetime and may not
# exceed the remaining lifetime of the Root CA.

cd "$(dirname "$0")/.."
source scripts/lib-pki.sh

FORCE=0
for arg in "$@"; do
  case "$arg" in
    --force) FORCE=1 ;;
    *) die "unknown argument '$arg' — usage: generate-server-cert.sh [--force]" ;;
  esac
done

KEY="certificates/server/server.key"
CSR="certificates/server/server.csr"
CRT="certificates/server/server.crt"

require_cmd openssl
require_file "$OPENSSL_CNF"
require_file "$SAN_CNF"
require_file "$CA_KEY"
require_file "$CA_CRT"
ensure_absent "$KEY" "$CSR" "$CRT"

[[ "$SERVER_CERT_DAYS" =~ ^[0-9]+$ ]] || die "SERVER_CERT_DAYS must be a positive integer (got '$SERVER_CERT_DAYS')"

# The leaf may not outlive its issuer.
if ! openssl x509 -checkend "$(( SERVER_CERT_DAYS * 86400 ))" -noout -in "$CA_CRT" >/dev/null; then
  die "SERVER_CERT_DAYS=$SERVER_CERT_DAYS exceeds the remaining Root CA lifetime — lower it or rotate the CA first"
fi

umask 077
openssl genrsa -out "$KEY" 2048

openssl req -new \
  -key "$KEY" \
  -config "$OPENSSL_CNF" \
  -reqexts v3_req \
  -subj "/O=Workslate/OU=Platform Engineering/CN=workslate-server" \
  -out "$CSR"

openssl x509 -req \
  -in "$CSR" \
  -CA "$CA_CRT" \
  -CAkey "$CA_KEY" \
  -CAcreateserial \
  -days "$SERVER_CERT_DAYS" \
  -sha256 \
  -extfile "$OPENSSL_CNF" \
  -extensions server_cert \
  -out "$CRT"

chmod 600 "$KEY" 2>/dev/null || true
chmod 644 "$CSR" "$CRT" 2>/dev/null || true

openssl verify -CAfile "$CA_CRT" "$CRT" >/dev/null \
  || die "generated server certificate does not verify against the Root CA"

echo "Server certificate generated (valid $SERVER_CERT_DAYS days):"
openssl x509 -in "$CRT" -noout -subject -issuer -dates
