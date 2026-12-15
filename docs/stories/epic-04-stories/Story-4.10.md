# Story 4.10 — Verify end-to-end mutual TLS between services

**Status:** Done ? scripts/mtls-e2e-test.sh implements the six-case automated handshake matrix (valid client, missing cert, foreign CA, hostname/chain verification) and writes evidence reports to gitignored reports/mtls-e2e-<timestamp>.txt per README section 'Handshake testing'. Verified 2026-12.

As a development team,
I want the generated PKI material exercised against a running Spring Boot service,
so that the epic's acceptance criteria are proven by real TLS handshakes rather than file-level checks alone.

## Acceptance Criteria

- A Spring Boot service started with the generated server keystore and truststore enforces client-certificate authentication on protected routes.
- A client presenting the generated client certificate completes the TLS handshake and reaches the service.
- A client presenting no certificate is rejected at the TLS layer or denied access, matching the `prod` profile's `server.ssl.client-auth` mode.
- A client presenting a certificate signed by an unrelated CA is rejected.
- The server certificate passes hostname and chain verification from the client's perspective.
- Test evidence (commands and sanitized output) is recorded in the validation report or README, consistent with the handshake procedures documented in Story 4.8.
- No private keys, store passwords, or certificates appear in committed artifacts, logs, or test output.

## Dependencies

- Story 4.9 (refactor sweep) must be complete so the verified artifacts are final.

## References

- Epic — [Certificate Management and mTLS](../../epics/epic-04-certificate.md), Acceptance Criteria
- Security guidance — [Security baseline](../../security.md), Verification and CI gates
