# Story 4.6 — Create the Java truststores

**Status:** Done ? truststores present in both formats (server/client-truststore.jks and .p12) and untracked; README reconciles the truststore-format decision. Verified 2026-12.

As a platform engineer,
I want the Root CA imported into server and client Java truststores,
so that each side of the mTLS connection trusts only certificates issued by the self-managed CA.

## Acceptance Criteria

- `truststores/server-truststore.jks` and `truststores/client-truststore.jks` each contain the Root CA certificate as a `trustedCertEntry` under a documented alias.
- Both stores use the format agreed in the truststore-format decision and are loadable by the JVM without additional providers.
- Store passwords are supplied through environment variables or prompted input, never hard-coded in scripts, written to committable files, or printed to logs.
- `keytool -list` confirms each truststore contains exactly the Root CA entry and no private keys.
- The generated truststores are excluded from source control.
- The truststore-generation step is included in `generate-keystores.sh` or a dedicated script, and the choice is documented.

## Decisions

- **Resolved — JKS vs PKCS12 truststores:** The epic specifies JKS truststores, but the security baseline references a PKCS#12 client truststore mount (`/run/secrets/client-truststore.p12`) for the `prod` profile. `generate-keystores.sh` produces both: `.jks` files are the canonical artifacts per the epic layout, and a `.p12` copy of each truststore is exported for the prod secret mounts. Recorded in `Workslate-PKI/README.md` (Truststore format).

## Dependencies

- Story 4.2 (Root CA certificate is the imported trust anchor).

## References

- Epic — [Certificate Management and mTLS](../../epics/epic-04-certificate.md), Story S6 and Technical Requirements
- Security guidance — [Security baseline](../../security.md), TLS and mTLS deployment boundary
