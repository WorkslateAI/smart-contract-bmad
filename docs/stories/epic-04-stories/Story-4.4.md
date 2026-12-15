# Story 4.4 — Generate and sign the client certificate

**Status:** Done ? scripts/generate-client-cert.sh exists with parameterized client identity support; certificates/client/{client.key,client.csr,client.crt} present; private key untracked. Verified 2026-12.

As a platform engineer,
I want a script that generates the client private key and CSR and signs it with the Root CA,
so that callers can authenticate to protected services with a trusted client certificate.

## Acceptance Criteria

- `scripts/generate-client-cert.sh` produces `certificates/client/client.key` (RSA 2048-bit), `certificates/client/client.csr`, and `certificates/client/client.crt` signed directly by the Root CA with SHA-256.
- The client certificate carries `extendedKeyUsage=clientAuth` and `basicConstraints=CA:FALSE`.
- `openssl verify -CAfile ca/root-ca.crt certificates/client/client.crt` succeeds.
- The certificate's validity period is configurable and no longer than the Root CA's lifetime.
- The script supports generating additional client identities (for example via a CN or output-name parameter) so more than one client certificate can be issued without editing the script.
- The client private key is never written to a committable path or printed to logs.
- Inspection confirms the EKU, issuer, signature algorithm, and key size.

## Dependencies

- Story 4.2 (Root CA must exist to sign the CSR).

## References

- Epic — [Certificate Management and mTLS](../../epics/epic-04-certificate.md), Story S4 and Technical Requirements
