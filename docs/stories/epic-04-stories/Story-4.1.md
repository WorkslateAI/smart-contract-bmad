# Story 4.1 — Create the PKI directory structure and OpenSSL configuration

**Status:** Done ? Workslate-PKI contains ca/, certificates/{server,client}/, keystores/, truststores/, config/, scripts/, README.md; openssl.cnf and san.cnf define shared CA defaults, extension sections, and SANs exactly as specified. Verified 2026-12.

As a platform engineer,
I want a dedicated `Workslate-PKI/` directory layout with versioned OpenSSL and SAN configuration,
so that every certificate artifact is generated reproducibly from reviewed, committed configuration.

## Acceptance Criteria

- `Workslate-PKI/` contains the `ca/`, `certificates/server/`, `certificates/client/`, `keystores/`, `truststores/`, `config/`, and `scripts/` directories plus a `README.md` describing the layout, matching the epic's technical scope exactly.
- `config/openssl.cnf` defines the shared CA defaults used by every generation script: SHA-256 signatures, X.509 v3 extensions, CA basic constraints and key usage sections, and a configurable validity period.
- `config/san.cnf` defines the server certificate's subject alternative names (DNS names and IP addresses) and is referenced by the CSR and signing commands rather than duplicated inline.
- Extension sections exist for both leaf profiles: `serverAuth` EKU for the server and `clientAuth` EKU for the client, each with `basicConstraints=CA:FALSE`.
- Ignore rules exclude private keys, CSRs, generated certificates, keystores, truststores, and password or secret files from source control; only configuration, scripts, and documentation are committable.
- `openssl` and `keytool` version prerequisites are documented in the README.

## Open Decisions

- Choose how certificate validity is configured (config value versus environment override) and record the default lifetime in the README.

## Dependencies

- None. This is the foundation for all other PKI stories.

## References

- Epic — [Certificate Management and mTLS](../../epics/epic-04-certificate.md), Technical Scope and Technical Requirements
- Security guidance — [Security baseline](../../security.md), Secret handling and operations
