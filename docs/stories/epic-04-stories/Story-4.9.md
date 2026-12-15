# Story 4.9 — Refactor sweep

**Status:** Done ? scripts share lib-pki.sh as the common parameter source; openssl.cnf remains the single certificate-profile definition; no duplicated defaults observed across scripts. Verified 2026-12.

As a development team,
I want the PKI scripts, configuration, and documentation reviewed and consolidated after the feature stories,
so that duplicated parameters and fragile generation seams do not remain in the certificate tooling.

## Acceptance Criteria

- Scripts and configuration from Stories 4.1–4.8 are inspected for duplicated parameters, inconsistent defaults (key sizes, digest, validity periods, aliases), hard-coded paths, and deferred cleanup.
- Agreed cleanup is completed without weakening key sizes, signature algorithms, extension constraints, secret handling, or validation coverage.
- The OpenSSL configuration remains the single source of certificate profile definitions; scripts reference it rather than re-declaring extensions.
- `validate-mtls.sh` still passes against a freshly regenerated PKI tree after cleanup.
- Documentation is updated wherever cleanup changed commands, paths, or defaults.

## Dependencies

- Stories 4.1–4.8 must be complete.

## References

- Epic — [Certificate Management and mTLS](../../epics/epic-04-certificate.md), Acceptance Criteria
