#!/usr/bin/env bash
# Validates every artifact generated under Workslate-PKI/ and exits
# non-zero on the first category containing a failure — safe to gate CI.
#
# Checks: CA properties, leaf chains, SAN/EKU/signature/key-size/CA flag/
# expiry on every leaf, keystore PrivateKeyEntry chains, truststore
# trustedCertEntry anchors, and a negative check that a certificate from
# an unrelated CA fails verification.
#
# Store passwords are read from the same env vars as generate-keystores.sh
# (or prompted interactively). The report never prints keys, passwords,
# or secret values.
#
# Env knobs: EXPIRY_WARNING_DAYS (default 30) — warn, don't fail, when a
# certificate expires within the window.

cd "$(dirname "$0")/.."
source scripts/lib-pki.sh

require_cmd openssl
require_cmd keytool

PASS=0
FAIL=0
WARN=0

report() { # report STATUS label [detail]
  local status="$1" label="$2" detail="${3:-}"
  case "$status" in
    PASS) PASS=$((PASS+1)) ;;
    FAIL) FAIL=$((FAIL+1)) ;;
    WARN) WARN=$((WARN+1)) ;;
  esac
  if [[ -n "$detail" ]]; then
    printf '%-4s  %s — %s\n' "$status" "$label" "$detail"
  else
    printf '%-4s  %s\n' "$status" "$label"
  fi
}

expect_ok() { # expect_ok LABEL CMD...
  local label="$1"; shift
  if "$@" >/dev/null 2>&1; then report PASS "$label"; else report FAIL "$label"; fi
}

expect_fail() { # expect_fail LABEL CMD...
  local label="$1"; shift
  if "$@" >/dev/null 2>&1; then report FAIL "$label" "expected failure but command succeeded"; else report PASS "$label"; fi
}

expect_grep() { # expect_grep LABEL FILE PATTERN
  local label="$1" file="$2" pattern="$3"
  if grep -Eq "$pattern" <<<"$file"; then report PASS "$label"; else report FAIL "$label" "missing: $pattern"; fi
}

echo "=== Workslate PKI validation report ==="
echo "root: $PKI_ROOT"
echo "date: $(date -u '+%Y-%m-%dT%H:%M:%SZ')"
echo

# --- Required inputs -------------------------------------------------------
MISSING=0
for f in "$CA_CRT" "$CA_KEY" \
         "certificates/server/server.crt" "certificates/server/server.key" \
         "certificates/client/client.crt" "certificates/client/client.key" \
         "keystores/server-keystore.p12" "keystores/client-keystore.p12" \
         "truststores/server-truststore.jks" "truststores/client-truststore.jks"; do
  if [[ -f "$f" ]]; then report PASS "exists: $f"; else report FAIL "exists: $f" "missing"; MISSING=1; fi
done
[[ "$MISSING" -eq 0 ]] || { echo; echo "FAIL: required artifacts missing — run the generation scripts first"; exit 1; }
echo

# --- Root CA ----------------------------------------------------------------
CA_TEXT="$(openssl x509 -in "$CA_CRT" -noout -text 2>/dev/null)"
expect_grep "CA signature is SHA-256"        "$CA_TEXT" 'Signature Algorithm: sha256WithRSAEncryption'
expect_grep "CA key is RSA-4096"             "$CA_TEXT" 'Public-Key: \(4096 bit\)'
expect_grep "CA basicConstraints CA:TRUE"    "$CA_TEXT" 'CA:TRUE'
expect_grep "CA keyUsage cert signing"       "$CA_TEXT" 'Certificate Sign'
ISSUER="$(openssl x509 -in "$CA_CRT" -noout -issuer -nameopt RFC2253)"
SUBJECT="$(openssl x509 -in "$CA_CRT" -noout -subject -nameopt RFC2253)"
[[ "${ISSUER#issuer=}" == "${SUBJECT#subject=}" ]] \
  && report PASS "CA is self-signed (issuer == subject)" \
  || report FAIL "CA is self-signed (issuer == subject)" "issuer=$ISSUER subject=$SUBJECT"
echo

# --- Leaf certificates ------------------------------------------------------
check_leaf() { # check_leaf LABEL CRT EXPECTED_EKU [NEED_SAN]
  local label="$1" crt="$2" eku="$3" need_san="${4:-}"
  local text; text="$(openssl x509 -in "$crt" -noout -text 2>/dev/null)"
  expect_ok "$label: chain verifies vs Root CA" openssl verify -CAfile "$CA_CRT" "$crt"
  expect_grep "$label: signature is SHA-256"  "$text" 'Signature Algorithm: sha256WithRSAEncryption'
  expect_grep "$label: key is RSA-2048"       "$text" 'Public-Key: \(2048 bit\)'
  expect_grep "$label: CA:FALSE"              "$text" 'CA:FALSE'
  expect_grep "$label: EKU $eku"              "$text" "$eku"
  if [[ -n "$need_san" ]]; then
    local sans; sans="$(openssl x509 -in "$crt" -noout -ext subjectAltName 2>/dev/null || true)"
    if grep -Eq 'DNS:|IP Address:' <<<"$sans"; then
      report PASS "$label: SAN entries present" "$(grep -Eo 'DNS:[^, ]+|IP Address:[^, ]+' <<<"$sans" | tr '\n' ' ')"
    else
      report FAIL "$label: SAN entries present" "no DNS/IP SAN found"
    fi
    # Parity with config/san.cnf — every configured name must be in the cert.
    local missing_sans="" configured
    configured="$(grep -Eo '^(DNS|IP)\.[0-9]+ *= *[^ ]+' "$SAN_CNF" 2>/dev/null | awk '{print $NF}')"
    while IFS= read -r name; do
      [[ -n "$name" ]] || continue
      grep -Fq "$name" <<<"$sans" || missing_sans+="$name "
    done <<<"$configured"
    if [[ -z "$missing_sans" ]]; then
      report PASS "$label: SANs match config/san.cnf"
    else
      report FAIL "$label: SANs match config/san.cnf" "missing from cert: $missing_sans"
    fi
  fi
  if openssl x509 -checkend 0 -noout -in "$crt" >/dev/null 2>&1; then
    if openssl x509 -checkend "$(( EXPIRY_WARNING_DAYS * 86400 ))" -noout -in "$crt" >/dev/null 2>&1; then
      report PASS "$label: validity window" "expires $(openssl x509 -in "$crt" -noout -enddate | cut -d= -f2)"
    else
      report WARN "$label: expires within $EXPIRY_WARNING_DAYS days" "$(openssl x509 -in "$crt" -noout -enddate | cut -d= -f2)"
    fi
  else
    report FAIL "$label: not expired" "certificate already expired"
  fi
}

check_leaf "server.crt" "certificates/server/server.crt" "TLS Web Server Authentication" "san"
check_leaf "client.crt" "certificates/client/client.crt" "TLS Web Client Authentication"
for extra in certificates/client/*.crt; do
  [[ "$(basename "$extra")" == "client.crt" ]] && continue
  check_leaf "$(basename "$extra")" "$extra" "TLS Web Client Authentication"
done
echo

# --- Keystores ---------------------------------------------------------------
check_keystore() { # check_keystore LABEL STORE PASS_ENV EXPECTED_ALIAS
  local label="$1" store="$2" env="$3" alias="$4"
  local pass; pass="$(resolve_password "$env" "$label")"
  export PKI_TMP_PASS="$pass"
  local entries; entries="$(keytool -list -storetype PKCS12 -keystore "$store" -storepass:env PKI_TMP_PASS 2>/dev/null)"
  if grep -q "PrivateKeyEntry" <<<"$entries" && grep -q "$alias" <<<"$entries"; then
    report PASS "$label: PrivateKeyEntry alias '$alias'"
  else
    report FAIL "$label: PrivateKeyEntry alias '$alias'" "entry not found or wrong password"
    return
  fi
  local verbose; verbose="$(keytool -list -v -storetype PKCS12 -keystore "$store" -storepass:env PKI_TMP_PASS 2>/dev/null)"
  local chain_len; chain_len="$(grep -c 'Certificate\[[0-9]*\]:' <<<"$verbose" || true)"
  if [[ "$chain_len" -ge 2 ]]; then
    report PASS "$label: chain length $chain_len (leaf + Root CA)"
  else
    report FAIL "$label: chain length $chain_len" "expected leaf + Root CA"
  fi
}

check_keystore "server-keystore.p12" "keystores/server-keystore.p12" SERVER_KEYSTORE_PASSWORD "workslate-server"
check_keystore "client-keystore.p12" "keystores/client-keystore.p12" CLIENT_KEYSTORE_PASSWORD "workslate-client"
echo

# --- Truststores -------------------------------------------------------------
check_truststore() { # check_truststore LABEL STORE TYPE PASS_ENV
  local label="$1" store="$2" type="$3" env="$4"
  local pass; pass="$(resolve_password "$env" "$label")"
  export PKI_TMP_PASS="$pass"
  local entries; entries="$(keytool -list -storetype "$type" -keystore "$store" -storepass:env PKI_TMP_PASS 2>/dev/null)"
  local count; count="$(grep -c 'trustedCertEntry' <<<"$entries" || true)"
  if [[ "$count" -eq 1 ]] && grep -q 'workslate-root-ca' <<<"$entries" && ! grep -q 'PrivateKeyEntry' <<<"$entries"; then
    report PASS "$label: single trustedCertEntry 'workslate-root-ca' ($type)"
  else
    report FAIL "$label: single trustedCertEntry 'workslate-root-ca' ($type)" "entries: $(grep -cE 'Entry' <<<"$entries")"
  fi
}

check_truststore "server-truststore.jks" "truststores/server-truststore.jks" JKS    SERVER_TRUSTSTORE_PASSWORD
check_truststore "client-truststore.jks" "truststores/client-truststore.jks" JKS    CLIENT_TRUSTSTORE_PASSWORD
check_truststore "server-truststore.p12" "truststores/server-truststore.p12" PKCS12 SERVER_TRUSTSTORE_PASSWORD
check_truststore "client-truststore.p12" "truststores/client-truststore.p12" PKCS12 CLIENT_TRUSTSTORE_PASSWORD
echo

# --- Negative check: a foreign CA must never verify --------------------------
TMPD="$(mktemp -d .pki-validate.XXXXXX)"
trap 'rm -rf "$TMPD"' EXIT
openssl req -x509 -newkey rsa:2048 -nodes -days 1 \
  -subj "/O=Untrusted/CN=foreign-ca" \
  -keyout "$TMPD/foreign.key" -out "$TMPD/foreign.crt" >/dev/null 2>&1
expect_fail "foreign-CA certificate rejected by our trust anchor" \
  openssl verify -CAfile "$CA_CRT" "$TMPD/foreign.crt"
expect_fail "server.crt rejected under foreign CA" \
  openssl verify -CAfile "$TMPD/foreign.crt" "certificates/server/server.crt"
echo

# --- Summary ------------------------------------------------------------------
echo "=== summary: $PASS passed, $WARN warnings, $FAIL failed ==="
[[ "$FAIL" -eq 0 ]]
