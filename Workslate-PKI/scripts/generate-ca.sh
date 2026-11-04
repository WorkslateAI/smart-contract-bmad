#!/usr/bin/env bash
# Generates the self-signed Workslate Root CA:
#   ca/root-ca.key  — RSA 4096-bit private key (mode 0600)
#   ca/root-ca.crt  — self-signed X.509, SHA-256, CA:TRUE
#
# The CA lifetime is configurable via CA_DAYS (default 3650). Re-running
# against an existing CA fails safely unless --force is given, because
# replacing the trust anchor silently invalidates every issued leaf.

cd "$(dirname "$0")/.."
source scripts/lib-pki.sh

FORCE=0
for arg in "$@"; do
  case "$arg" in
    --force) FORCE=1 ;;
    *) die "unknown argument '$arg' — usage: generate-ca.sh [--force]" ;;
  esac
done

require_cmd openssl
require_file "$OPENSSL_CNF"
ensure_absent "$CA_KEY" "$CA_CRT"

[[ "$CA_DAYS" =~ ^[0-9]+$ ]] || die "CA_DAYS must be a positive integer (got '$CA_DAYS')"

umask 077
openssl genrsa -out "$CA_KEY" 4096

openssl req -x509 -new -nodes \
  -key "$CA_KEY" \
  -sha256 \
  -days "$CA_DAYS" \
  -config "$OPENSSL_CNF" \
  -extensions v3_ca \
  -out "$CA_CRT"

chmod 600 "$CA_KEY" 2>/dev/null || true
chmod 644 "$CA_CRT" 2>/dev/null || true

echo "Root CA generated (valid $CA_DAYS days):"
openssl x509 -in "$CA_CRT" -noout -subject -issuer -dates
openssl x509 -in "$CA_CRT" -noout -text | grep -E "Public-Key|Signature Algorithm|CA:(TRUE|FALSE)" | sort -u
