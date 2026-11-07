# Workslate PKI — Certificate Management and mTLS

Self-managed PKI tooling for Workslate. A self-signed RSA-4096 Root CA
directly signs RSA-2048 server and client certificates, which are packaged
into Java keystores/truststores for mutual TLS between Spring Boot services.

> **Never commit** private keys, CSRs, generated certificates, keystores,
> truststores, serial files, or password/secret files. `.gitignore` in this
> directory already excludes them — only `config/`, `scripts/`,
> `README.md`, and `.gitkeep` placeholders are committable. Generated
> stores are distributed through the deployment secret manager.

## Prerequisites

- **Bash** (Git Bash on Windows; scripts set `MSYS2_ARG_CONV_EXCL` to keep
  OpenSSL `-subj` DNs intact)
- **OpenSSL ≥ 1.1.1** (verified on 1.1.1k; uses `.include`, `-CAcreateserial`,
  `x509 -checkend`, `-reqexts`)
- **keytool from JDK ≥ 11** (verified on JDK 21; uses `-storepass:env`)
- **curl** (handshake testing only)

Run every command from this directory — `config/openssl.cnf` includes
`config/san.cnf` via a working-directory-relative `.include`.

## Layout

```
Workslate-PKI/
├── ca/                        # Root CA (generated)
│   ├── root-ca.key            #   RSA-4096 CA private key — SECRET
│   ├── root-ca.crt            #   self-signed CA certificate
│   └── root-ca.srl            #   OpenSSL serial bookkeeping
├── certificates/
│   ├── server/                # server.{key,csr,crt} — leaf for TLS serverAuth
│   └── client/                # client.{key,csr,crt} + optional extra
│                              #   identities: <name>.{key,csr,crt}
├── keystores/                 # server-keystore.p12, client-keystore.p12
├── truststores/               # {server,client}-truststore.jks (+ .p12 copies)
├── config/
│   ├── openssl.cnf            # single source of cert profiles/digests/DN
│   └── san.cnf                # subjectAltName = @alt_names definitions
├── scripts/
│   ├── lib-pki.sh             # shared helpers (sourced, not executed)
│   ├── generate-ca.sh
│   ├── generate-server-cert.sh
│   ├── generate-client-cert.sh
│   ├── generate-keystores.sh
│   ├── validate-mtls.sh
│   └── mtls-e2e-test.sh
└── README.md
```

## Certificate policy

| Property            | Root CA                  | Server leaf            | Client leaf            |
|---------------------|--------------------------|------------------------|------------------------|
| Key                 | RSA 4096                 | RSA 2048               | RSA 2048               |
| Signature           | SHA-256                  | SHA-256                | SHA-256                |
| basicConstraints    | critical, CA:TRUE        | CA:FALSE               | CA:FALSE               |
| keyUsage            | cRLSign, keyCertSign     | digitalSignature, keyEncipherment | digitalSignature |
| extendedKeyUsage    | —                        | serverAuth             | clientAuth             |
| SAN                 | —                        | `config/san.cnf`       | —                      |
| Default validity    | `CA_DAYS=3650`           | `SERVER_CERT_DAYS=825` | `CLIENT_CERT_DAYS=825` |

**Validity mechanism (decision, Story 4.1):** lifetimes are configured
through environment variables — `CA_DAYS`, `SERVER_CERT_DAYS`,
`CLIENT_CERT_DAYS` — with the defaults above recorded in
`scripts/lib-pki.sh`. Leaf validity may not exceed the remaining Root CA
lifetime; the scripts fail early if it would.

**SAN entries** live only in `config/san.cnf` (`[ alt_names ]`), referenced
via `subjectAltName = @alt_names` from both the CSR profile (`v3_req`) and
the signing profile (`server_cert`). Defaults ship `DNS:workslate.ai`,
`DNS:ai.workslate`, `IP:127.0.0.1` — edit to match the deployment DNS.

## Generation order

```bash
cd Workslate-PKI

bash scripts/generate-ca.sh            # 1. Root CA (CA_DAYS)
bash scripts/generate-server-cert.sh   # 2. server key/CSR/cert (SERVER_CERT_DAYS)
bash scripts/generate-client-cert.sh   # 3. client key/CSR/cert (CLIENT_CERT_DAYS)

# generate-keystores.sh prompts for each store password on the terminal
# (interactive TTY required — environment variables are not used):
bash scripts/generate-keystores.sh     # 4. PKCS12 keystores + JKS/PKCS12 truststores

bash scripts/validate-mtls.sh          # 5. full artifact validation, exit 0/1
```

- All scripts refuse to overwrite existing artifacts; pass `--force` to
  replace. `generate-ca.sh --force` issues a **new trust anchor** — every
  previously signed leaf must be reissued (see Rotation).
- Additional client identities: `bash scripts/generate-client-cert.sh billing`
  → `certificates/client/billing.{key,csr,crt}` with `CN=workslate-billing`.
- `generate-keystores.sh` collects each store password with `read -s`
  from the terminal — a TTY is required, and env vars are never
  consulted. `validate-mtls.sh` / `mtls-e2e-test.sh` accept the
  `*_KEYSTORE_PASSWORD` / `*_TRUSTSTORE_PASSWORD` env vars, prompting
  only when unset; non-interactive runs with unset vars fail fast.

## Store inventory

| Store | Format | Contents | Alias |
|-------|--------|----------|-------|
| `keystores/server-keystore.p12`   | PKCS12 | server key + leaf + CA chain | `workslate-server` |
| `keystores/client-keystore.p12`   | PKCS12 | client key + leaf + CA chain | `workslate-client` |
| `truststores/server-truststore.jks` | JKS | Root CA only | `workslate-root-ca` |
| `truststores/client-truststore.jks` | JKS | Root CA only | `workslate-root-ca` |
| `truststores/*-truststore.p12`    | PKCS12 | Root CA only | `workslate-root-ca` |

**Truststore format (decision, Story 4.6):** the epic names JKS truststores
and they are generated as such. The `prod` profile, however, pins
`server.ssl.trust-store-type: PKCS12` and mounts
`/run/secrets/client-truststore.p12`, so each JKS truststore is also
exported to PKCS12. Mount the `.p12` copies in production; keep the `.jks`
files as the canonical artifacts per the epic layout.
Truststore generation is part of `generate-keystores.sh` (one step for all
Java store material).

## Validation

```bash
bash scripts/validate-mtls.sh
```

Checks every artifact: CA key size/signature/`CA:TRUE`/self-signed, leaf
chains vs `ca/root-ca.crt`, leaf EKU/SAN/SHA-256/RSA-2048/`CA:FALSE`/expiry
(warns within `EXPIRY_WARNING_DAYS=30`), keystore `PrivateKeyEntry` +
full chain, truststore single `trustedCertEntry` (both JKS and PKCS12),
and a negative check that a foreign-CA certificate fails verification.
Output is a per-check PASS/WARN/FAIL report — no keys, passwords, or
secrets are printed — and the exit code is non-zero on any failure, so it
can gate CI (`EXPIRY_WARNING_DAYS` is configurable).

## Spring Boot `prod` wiring

`modules/contracts/src/main/resources/application-prod.yaml` binds TLS to
these env vars — map the generated files as follows:

| `prod` env var | Generated artifact |
|----------------|--------------------|
| `SERVER_SSL_KEY_STORE_PATH`     | `keystores/server-keystore.p12` → mount at `/run/secrets/server-keystore.p12` |
| `SERVER_SSL_KEY_STORE_PASSWORD` | server-keystore password entered at the generation prompt |
| `SERVER_SSL_TRUST_STORE_PATH`   | `truststores/client-truststore.p12` → mount at `/run/secrets/client-truststore.p12` |
| `SERVER_SSL_TRUST_STORE_PASSWORD` | client-truststore password entered at the generation prompt |
| `SERVER_SSL_ENABLED`            | `true` |
| `SERVER_SSL_CLIENT_AUTH`        | `want` (connector requests a cert; health probes work without one) |

`ProductionProfileValidator` fails startup if any of these are missing or
weakened. `server.ssl.key-store-type` / `trust-store-type` are `PKCS12` —
use the `.p12` files, not `.jks`. On the client side, load
`keystores/client-keystore.p12` as the identity store and
`truststores/server-truststore.p12` (or `root-ca.crt`) as the trust
material in the HTTP client (e.g. Java `SSLContext`/`WebClient`
`SslContext`, curl `--cert/--key/--cacert`).

## Handshake testing

With the service running TLS on `127.0.0.1:8443`:

```bash
# 1. Valid client certificate — handshake completes, HTTP layer reached
openssl s_client -connect 127.0.0.1:8443 \
  -cert certificates/client/client.crt -key certificates/client/client.key \
  -CAfile ca/root-ca.crt -verify_return_error </dev/null
curl --cacert ca/root-ca.crt \
  --cert certificates/client/client.crt --key certificates/client/client.key \
  https://127.0.0.1:8443/actuator/health

# 2. Missing client certificate — TLS succeeds under `want`, protected
#    routes deny access (401 without JWT / 403 after authentication);
#    health probes stay public by design.
curl --cacert ca/root-ca.crt https://127.0.0.1:8443/actuator/health     # 200
curl --cacert ca/root-ca.crt https://127.0.0.1:8443/api/chain/status    # 401/403

# 3. Certificate from an unrelated CA — TLS handshake itself fails
openssl req -x509 -newkey rsa:2048 -nodes -days 1 \
  -subj "/O=Untrusted/CN=foreign" -keyout /tmp/f.key -out /tmp/f.crt
curl --cacert ca/root-ca.crt --cert /tmp/f.crt --key /tmp/f.key \
  https://127.0.0.1:8443/actuator/health    # SSL certificate problem / handshake failure
```

> **TLS 1.3 caveat:** Tomcat/JSSE cannot perform TLS 1.3 post-handshake
> authentication, so under `client-auth=want` a TLS 1.3 client is never
> asked for a certificate. Add `--tls-max 1.2` (curl) or `-tls1_2`
> (s_client) to the cert-bearing checks above — this exercises the same
> `want` behavior a TLS 1.2 client sees in prod, where the connector
> requests and verifies the certificate during the handshake.

`scripts/mtls-e2e-test.sh` automates the full matrix against the contracts
bootJar (`./gradlew :modules:contracts:bootJar`): it starts a throwaway
MongoDB container, runs the app with `server.ssl.*` pointed at the
generated PKCS12 stores and `client-auth=want`, then writes a sanitized
evidence report to `reports/mtls-e2e-<timestamp>.txt` (gitignored).

Verified run (sanitized output, 2026-11-04):

```
PASS  valid client cert: TLS + hostname/chain verified, liveness 200
PASS  valid client cert: protected route reached (401 needs JWT)
PASS  openssl s_client: peer chain verifies against Root CA
PASS  no client cert: liveness probe still allowed (want mode)
PASS  no client cert: protected route denied (401 unauthenticated)
PASS  foreign-CA client cert: TLS handshake rejected (sslv3 alert certificate unknown)
summary: 6 passed, 0 failed
```

## Rotation, reissue, revocation

Consistent with `docs/security.md` and `deployment/SECURITY.md`: the
application reads keystore/truststore material **at startup only** — there
is no hot-reload; every rotation requires an atomic secret update plus a
rolling restart.

1. Reissue leaves: `bash scripts/generate-server-cert.sh --force` (or
   `generate-client-cert.sh <name> --force`), rebuild the affected
   keystore (`generate-keystores.sh --force`), update the mounted secret,
   roll instances.
2. Rotate the CA / trust anchor: `generate-ca.sh --force`, reissue every
   leaf, temporarily ship **both** old and new anchors in the client
   truststore, roll, then drop the old anchor and roll again.
3. Compromised client: remove its trust anchor (no per-leaf CRL/OCSP in
   this setup — revocation is trust-anchor level), update the secret,
   roll immediately; if clients share the CA anchor, rotate the CA and
   reissue.
4. Compromised server key: reissue server cert + keystore, roll, verify
   clients reject the retired identity.

## Refactor sweep notes (Story 4.9)

Single sources of truth: certificate profiles/digest/DN defaults →
`config/openssl.cnf`; SANs → `config/san.cnf`; paths, lifetimes, password
resolution, and guards → `scripts/lib-pki.sh`. Scripts declare no
extensions inline and share one alias/password/key-size policy; a fresh
regeneration + `validate-mtls.sh` run is the sweep's regression gate.
