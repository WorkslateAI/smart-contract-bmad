# Story 4.7 — Validate certificates, keystores, and truststores

**Status:** Done ? scripts/validate-mtls.sh implements chain verification, SAN/EKU/algorithm/key-size/expiry checks, keystore/truststore inspection, and the negative foreign-CA check. Verified 2026-12.

As a platform engineer,
I want an automated validation script that checks every generated artifact,
so that misconfigured certificates or stores are caught before they are mounted into services.

## Acceptance Criteria

- `scripts/validate-mtls.sh` verifies the server and client certificate chains against `ca/root-ca.crt` and fails on any verification error.
- The script checks each leaf certificate's SAN entries, EKU values, signature algorithm (SHA-256), key size (RSA 2048), CA flag (`CA:FALSE`), and expiry; it reports certificates expiring within a configurable warning window.
- The script inspects both keystores for the expected `PrivateKeyEntry` aliases and full chains, and both truststores for the Root CA `trustedCertEntry`.
- The script performs a negative check: a certificate not signed by the Root CA fails verification.
- Results are written as a validation report (console output or file) listing every check and its pass/fail status; the script exits non-zero on any failure so it can gate CI.
- The report contains no private key material, passwords, or secret values.

## Dependencies

- Story 4.5 (keystores) and Story 4.6 (truststores); transitively the full generation chain.

## References

- Epic — [Certificate Management and mTLS](../../epics/epic-04-certificate.md), Story S7 and Acceptance Criteria
- Security guidance — [Security baseline](../../security.md), Verification and CI gates
