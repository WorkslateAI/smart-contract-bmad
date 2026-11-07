#!/usr/bin/env bash
# Shared helpers for the Workslate PKI scripts. Sourced, never executed.
#
# Centralizes the PKI root, certificate authority paths, configurable
# validity periods, input guards, and secret handling so individual
# scripts stay consistent (see the refactor sweep notes in README.md).

set -euo pipefail

# Git Bash/MSYS2 rewrites arguments that look like POSIX paths (e.g. the
# "-subj /O=.../CN=..." DN) into Windows paths. All script paths are
# relative, so disable argument conversion entirely. No-op on Linux/macOS.
export MSYS2_ARG_CONV_EXCL='*'

PKI_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$PKI_ROOT"

OPENSSL_CNF="config/openssl.cnf"
SAN_CNF="config/san.cnf"
CA_KEY="ca/root-ca.key"
CA_CRT="ca/root-ca.crt"

# Validity periods are configurable through environment variables; the
# defaults below are the recorded policy lifetimes (see README.md).
CA_DAYS="${CA_DAYS:-3650}"                 # Root CA: 10 years
SERVER_CERT_DAYS="${SERVER_CERT_DAYS:-825}" # Server leaf: ~27 months
CLIENT_CERT_DAYS="${CLIENT_CERT_DAYS:-825}" # Client leaf: ~27 months
EXPIRY_WARNING_DAYS="${EXPIRY_WARNING_DAYS:-30}" # validate-mtls.sh warn window

die() { echo "error: $*" >&2; exit 1; }

require_cmd() {
  command -v "$1" >/dev/null 2>&1 || die "required tool not on PATH: $1"
}

require_file() {
  [[ -f "$1" ]] || die "missing required file: $1 (run the earlier generation step first)"
}

# ensure_absent FILE... — refuse to overwrite existing artifacts unless the
# caller passed --force and set FORCE=1.
ensure_absent() {
  local existing=()
  for f in "$@"; do
    [[ -e "$f" ]] && existing+=("$f")
  done
  if [[ "${#existing[@]}" -gt 0 && "${FORCE:-0}" -ne 1 ]]; then
    die "refusing to overwrite: ${existing[*]} — re-run with --force to replace"
  fi
}

# resolve_password ENV_VAR LABEL
# Echoes the store password to stdout. Sources it from the named environment
# variable, or prompts interactively (no echo) when unset. Never logs or
# persists the value.
resolve_password() {
  local var="$1" label="$2"
  local value="${!var:-}"
  if [[ -z "$value" ]]; then
    if [[ -t 0 ]]; then
      read -r -s -p "$label password: " value || true
      echo >&2
    else
      die "$label password not supplied — export $var (non-interactive shell)"
    fi
  fi
  [[ -n "$value" ]] || die "$label password must not be empty"
  printf '%s' "$value"
}

# prompt_password LABEL
# Echoes the store password to stdout. Always reads it from an interactive
# terminal prompt (no echo); environment variables are not consulted. Fails
# fast when no TTY is attached so non-interactive runs cannot silently
# skip the required prompt (Story 4.5). Never logs or persists the value.
prompt_password() {
  local label="$1" value
  if [[ -t 0 ]]; then
    read -r -s -p "$label password: " value || true
    echo >&2
  else
    die "$label password requires an interactive terminal prompt — re-run in a TTY"
  fi
  [[ -n "$value" ]] || die "$label password must not be empty"
  printf '%s' "$value"
}
