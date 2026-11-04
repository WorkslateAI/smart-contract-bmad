#!/usr/bin/env bash
# Generates a client private key + CSR and signs it with the Root CA:
#   certificates/client/<name>.key — RSA 2048-bit private key (mode 0600)
#   certificates/client/<name>.csr — PKCS#10 CSR
#   certificates/client/<name>.crt — leaf signed by ca/root-ca.crt (SHA-256,
#                                    clientAuth EKU, CA:FALSE)
#
# Usage: generate-client-cert.sh [name] [--force]
#   name  Output base name and CN suffix (default: "client" →
#         CN=workslate-client). Pass a distinct name to issue additional
#         client identities without editing this script, e.g.
#         `generate-client-cert.sh billing` → CN=workslate-billing.
#
# CLIENT_CERT_DAYS (default 825) controls the leaf lifetime and may not
# exceed the remaining lifetime of the Root CA.

cd "$(dirname "$0")/.."
source scripts/lib-pki.sh

FORCE=0
NAME="client"
for arg in "$@"; do
  case "$arg" in
    --force) FORCE=1 ;;
    *) NAME="$arg" ;;
  esac
done

[[ "$NAME" =~ ^[A-Za-z0-9][A-Za-z0-9_-]*$ ]] || die "invalid name '$NAME' — use letters, digits, '-' or '_'"

KEY="certificates/client/${NAME}.key"
CSR="certificates/client/${NAME}.csr"
CRT="certificates/client/${NAME}.crt"

require_cmd openssl
require_file "$OPENSSL_CNF"
require_file "$CA_KEY"
require_file "$CA_CRT"
ensure_absent "$KEY" "$CSR" "$CRT"

[[ "$CLIENT_CERT_DAYS" =~ ^[0-9]+$ ]] || die "CLIENT_CERT_DAYS must be a positive integer (got '$CLIENT_CERT_DAYS')"

if ! openssl x509 -checkend "$(( CLIENT_CERT_DAYS * 86400 ))" -noout -in "$CA_CRT" >/dev/null; then
  die "CLIENT_CERT_DAYS=$CLIENT_CERT_DAYS exceeds the remaining Root CA lifetime — lower it or rotate the CA first"
fi

umask 077
openssl genrsa -out "$KEY" 2048

openssl req -new \
  -key "$KEY" \
  -config "$OPENSSL_CNF" \
  -subj "/O=Workslate/OU=Platform Engineering/CN=workslate-${NAME}" \
  -out "$CSR"

openssl x509 -req \
  -in "$CSR" \
  -CA "$CA_CRT" \
  -CAkey "$CA_KEY" \
  -CAcreateserial \
  -days "$CLIENT_CERT_DAYS" \
  -sha256 \
  -extfile "$OPENSSL_CNF" \
  -extensions client_cert \
  -out "$CRT"

chmod 600 "$KEY" 2>/dev/null || true
chmod 644 "$CSR" "$CRT" 2>/dev/null || true

openssl verify -CAfile "$CA_CRT" "$CRT" >/dev/null \
  || die "generated client certificate does not verify against the Root CA"

echo "Client certificate generated (valid $CLIENT_CERT_DAYS days):"
openssl x509 -in "$CRT" -noout -subject -issuer -dates
