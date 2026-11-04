#!/usr/bin/env bash
# Packages generated PKI material into Java stores:
#   keystores/server-keystore.p12    — server key + leaf + Root CA chain
#   keystores/client-keystore.p12    — client key + leaf + Root CA chain
#   truststores/server-truststore.jks — Root CA as trustedCertEntry (JKS)
#   truststores/client-truststore.jks — Root CA as trustedCertEntry (JKS)
#   truststores/server-truststore.p12 — Root CA (PKCS12 copy for prod mounts)
#   truststores/client-truststore.p12 — Root CA (PKCS12 copy for prod mounts)
#
# Store passwords come from environment variables or an interactive prompt —
# never hard-coded, logged, or persisted:
#   SERVER_KEYSTORE_PASSWORD / CLIENT_KEYSTORE_PASSWORD
#   SERVER_TRUSTSTORE_PASSWORD / CLIENT_TRUSTSTORE_PASSWORD
#
# Aliases (documented, stable):
#   keystores:   workslate-server / workslate-client  (PrivateKeyEntry)
#   truststores: workslate-root-ca                    (trustedCertEntry)
#
# The prod profile pins server.ssl.trust-store-type: PKCS12 and mounts
# /run/secrets/client-truststore.p12 — the .p12 truststore copies exist so
# those mounts need no conversion step (JKS retained per the epic layout).

cd "$(dirname "$0")/.."
source scripts/lib-pki.sh

FORCE=0
for arg in "$@"; do
  case "$arg" in
    --force) FORCE=1 ;;
    *) die "unknown argument '$arg' — usage: generate-keystores.sh [--force]" ;;
  esac
done

require_cmd openssl
require_cmd keytool
require_file "$CA_CRT"
require_file "certificates/server/server.key"
require_file "certificates/server/server.crt"
require_file "certificates/client/client.key"
require_file "certificates/client/client.crt"

STORES=(
  "keystores/server-keystore.p12"
  "keystores/client-keystore.p12"
  "truststores/server-truststore.jks"
  "truststores/client-truststore.jks"
  "truststores/server-truststore.p12"
  "truststores/client-truststore.p12"
)
ensure_absent "${STORES[@]}"
[[ "$FORCE" -eq 1 ]] && rm -f "${STORES[@]}"

# Resolve every password up front so the script cannot half-generate.
KS_SERVER_PASS="$(resolve_password SERVER_KEYSTORE_PASSWORD "server keystore")"
KS_CLIENT_PASS="$(resolve_password CLIENT_KEYSTORE_PASSWORD "client keystore")"
TS_SERVER_PASS="$(resolve_password SERVER_TRUSTSTORE_PASSWORD "server truststore")"
TS_CLIENT_PASS="$(resolve_password CLIENT_TRUSTSTORE_PASSWORD "client truststore")"

umask 077

# --- PKCS12 keystores: private key + leaf certificate + Root CA chain -------

export PKI_TMP_PASS="$KS_SERVER_PASS"
openssl pkcs12 -export \
  -inkey "certificates/server/server.key" \
  -in "certificates/server/server.crt" \
  -certfile "$CA_CRT" \
  -name "workslate-server" \
  -out "keystores/server-keystore.p12" \
  -passout env:PKI_TMP_PASS

export PKI_TMP_PASS="$KS_CLIENT_PASS"
openssl pkcs12 -export \
  -inkey "certificates/client/client.key" \
  -in "certificates/client/client.crt" \
  -certfile "$CA_CRT" \
  -name "workslate-client" \
  -out "keystores/client-keystore.p12" \
  -passout env:PKI_TMP_PASS
unset PKI_TMP_PASS

# --- JKS truststores: Root CA as the only trusted anchor --------------------

export PKI_TMP_PASS="$TS_SERVER_PASS"
keytool -importcert -noprompt \
  -alias "workslate-root-ca" \
  -file "$CA_CRT" \
  -keystore "truststores/server-truststore.jks" \
  -storetype JKS \
  -storepass:env PKI_TMP_PASS

export PKI_TMP_PASS="$TS_CLIENT_PASS"
keytool -importcert -noprompt \
  -alias "workslate-root-ca" \
  -file "$CA_CRT" \
  -keystore "truststores/client-truststore.jks" \
  -storetype JKS \
  -storepass:env PKI_TMP_PASS

# --- PKCS12 truststore copies for the prod secret mounts --------------------

export PKI_TMP_PASS="$TS_SERVER_PASS"
keytool -importkeystore -noprompt \
  -srckeystore "truststores/server-truststore.jks" -srcstoretype JKS \
  -srcstorepass:env PKI_TMP_PASS \
  -destkeystore "truststores/server-truststore.p12" -deststoretype PKCS12 \
  -deststorepass:env PKI_TMP_PASS

export PKI_TMP_PASS="$TS_CLIENT_PASS"
keytool -importkeystore -noprompt \
  -srckeystore "truststores/client-truststore.jks" -srcstoretype JKS \
  -srcstorepass:env PKI_TMP_PASS \
  -destkeystore "truststores/client-truststore.p12" -deststoretype PKCS12 \
  -deststorepass:env PKI_TMP_PASS
unset PKI_TMP_PASS

echo "Generated:"
echo "  keystores/server-keystore.p12   (alias workslate-server)"
echo "  keystores/client-keystore.p12   (alias workslate-client)"
echo "  truststores/server-truststore.jks + .p12 (alias workslate-root-ca)"
echo "  truststores/client-truststore.jks + .p12 (alias workslate-root-ca)"
