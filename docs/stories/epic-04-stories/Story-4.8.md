# Story 4.8 — Document Spring Boot mTLS configuration and handshake testing

**Status:** Done ? Workslate-PKI/README.md documents generation order, validation command, Spring Boot server.ssl mapping, and openssl s_client / curl handshake procedures including negative cases. Verified 2026-12.

As a platform engineer,
I want a complete integration guide for wiring the generated stores into the Spring Boot `prod` profile,
so that operators can enable mutual TLS and verify it without guessing at configuration.

## Acceptance Criteria

- `Workslate-PKI/README.md` documents the full generation order (CA, server, client, stores) and the validation command from Story 4.7.
- The guide maps the generated files to the Spring Boot settings used by the `prod` profile — `server.ssl.key-store`, `server.ssl.trust-store`, `server.ssl.client-auth`, and the `SERVER_SSL_*` environment variables and secret mount paths recorded in the security baseline — and reconciles the truststore-format decision from Story 4.6.
- The guide includes handshake test procedures using `openssl s_client` and/or `curl --cert`, covering: a valid client certificate establishing TLS, a missing client certificate being rejected, and a certificate from an untrusted CA being rejected.
- Client-side configuration for outbound mTLS calls (loading the client keystore and truststore into an HTTP client) is described.
- Rotation, reissue, and revocation notes are consistent with the security baseline's certificate rotation procedure, including that the application does not hot-reload trust material.
- The documentation states that private keys, keystores, truststores, and passwords must never be committed.

## Dependencies

- Stories 4.1–4.7 (documents the completed generation and validation workflow).

## References

- Epic — [Certificate Management and mTLS](../../epics/epic-04-certificate.md), Story S8 and Acceptance Criteria
- Security guidance — [Security baseline](../../security.md), TLS and mTLS deployment boundary; Certificate rotation and revocation
