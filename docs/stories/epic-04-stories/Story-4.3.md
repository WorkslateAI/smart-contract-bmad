# Story 4.3 — Generate and sign the server certificate

**Status:** Done ? scripts/generate-server-cert.sh exists; certificates/server/{server.key,server.csr,server.crt} present with SAN config driven by config/san.cnf; private key untracked. Verified 2026-12.

As a platform engineer,
I want a script that generates the server private key and CSR and signs it with the Root CA,
so that Spring Boot services can present a CA-signed identity for TLS termination.

## Acceptance Criteria

- `scripts/generate-server-cert.sh` produces `certificates/server/server.key` (RSA 2048-bit), `certificates/server/server.csr`, and `certificates/server/server.crt` signed directly by the Root CA with SHA-256.
- The server certificate carries `extendedKeyUsage=serverAuth`, `basicConstraints=CA:FALSE`, and the DNS and IP subject alternative names defined in `config/san.cnf`.
- `openssl verify -CAfile ca/root-ca.crt certificates/server/server.crt` succeeds.
- The certificate's validity period is configurable and no longer than the Root CA's lifetime.
- The server private key is never written to a committable path or printed to logs.
- Inspection confirms the SAN entries, EKU, issuer, signature algorithm, and key size.

## Dependencies

- Story 4.2 (Root CA must exist to sign the CSR).

## References

- Epic — [Certificate Management and mTLS](../../epics/epic-04-certificate.md), Story S3 and Technical Requirements
