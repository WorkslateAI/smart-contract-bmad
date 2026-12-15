# Story 4.2 — Generate the self-signed Root CA

**Status:** Done ? scripts/generate-ca.sh exists and ca/root-ca.crt (self-signed, CA:TRUE) is present; the CA private key is not tracked in git (git ls-files confirms). Verified 2026-12.

As a platform engineer,
I want a repeatable script that creates a self-signed RSA 4096-bit Root CA,
so that server and client certificates share a self-managed trust anchor with no external CA dependency.

## Acceptance Criteria

- `scripts/generate-ca.sh` produces `ca/root-ca.key` (RSA 4096-bit) and `ca/root-ca.crt` (self-signed X.509 with a SHA-256 signature).
- The CA certificate carries `basicConstraints=critical,CA:TRUE` and a key usage appropriate for certificate signing (`keyCertSign`, `cRLSign`); issuer equals subject.
- The validity period is configurable through the agreed mechanism from Story 4.1, and the chosen lifetime is recorded in the README.
- The CA private key and any password material are never written to a committable path or printed to logs.
- Re-running the script against an existing CA either fails safely or requires an explicit force flag; it never silently replaces a CA that has already signed leaf certificates.
- Inspection (`openssl x509 -text -noout`) confirms key size, signature algorithm, CA constraint, and validity dates.

## Dependencies

- Story 4.1 (directory structure and OpenSSL configuration).

## References

- Epic — [Certificate Management and mTLS](../../epics/epic-04-certificate.md), Story S2 and Acceptance Criteria
