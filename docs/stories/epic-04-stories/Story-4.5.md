# Story 4.5 — Create the PKCS12 keystores

**Status:** Done ? scripts/generate-keystores.sh exists; keystores/server-keystore.p12 and client-keystore.p12 present and untracked in git; passwords are not committed. Verified 2026-12.

As a platform engineer,
I want a script that packages each private key with its certificate chain into Java-compatible PKCS12 keystores,
so that Spring Boot services can load their identities through the standard `server.ssl.key-store` mechanism.

## Acceptance Criteria

- `scripts/generate-keystores.sh` produces `keystores/server-keystore.p12` (server private key plus server certificate and Root CA chain) and `keystores/client-keystore.p12` (client private key plus client certificate and Root CA chain).
- Both stores are `PKCS12` format with documented, consistent entry aliases.
- The script prompts for the store passwords on the terminal (interactive input); passwords are never hard-coded in scripts, written to committable files, or printed to logs.
- `keytool -list -storetype PKCS12` confirms each keystore contains a `PrivateKeyEntry` with a certificate chain that terminates at the Root CA.
- The generated keystores are excluded from source control.
- The script fails fast with a clear error if a required key or certificate input is missing.

## Dependencies

- Story 4.3 (server certificate and key) and Story 4.4 (client certificate and key).

## References

- Epic — [Certificate Management and mTLS](../../epics/epic-04-certificate.md), Story S5 and Technical Requirements
- Security guidance — [Security baseline](../../security.md), TLS and mTLS deployment boundary
