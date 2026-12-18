# Production TLS and security operations

## Deployment contract

The production application terminates TLS itself on port `443`; no ingress, TLS proxy, or forwarded-certificate trust is configured in this repository. Clients validate the application server certificate. Configure a secret-mounted PKCS#12 server keystore and client truststore at `/run/secrets/server-keystore.p12` and `/run/secrets/client-truststore.p12`, or override the paths. Never bake either store or its password into the image.

Provide these runtime settings from the deployment secret/configuration service:

| Setting | Requirement |
| --- | --- |
| `SERVER_SSL_KEY_STORE_PATH` / `SERVER_SSL_KEY_STORE_PASSWORD` | Existing server PKCS#12 key store and password |
| `SERVER_SSL_TRUST_STORE_PATH` / `SERVER_SSL_TRUST_STORE_PASSWORD` | Existing PKCS#12 store containing only approved client trust anchors |
| `SERVER_SSL_ENABLED` | Must be `true` |
| `SERVER_SSL_CLIENT_AUTH` | Must be `want`: the connector requests but does not globally require a client certificate |
| `KEYCLOAK_ISSUER_URI` / `APP_SECURITY_JWT_AUDIENCE` | Issuer URI and audience for the Keycloak-backed OAuth2 JWT resource server (audience defaults to `KEYCLOAK_CLIENT_ID`) |
| `KEYCLOAK_JWK_SET_URI` | Optional JWK endpoint override when the issuer's front-channel URL differs from the application's internal URL |

The `prod` profile fails startup when these properties are missing, HTTPS is disabled, client-auth is not `want`, or MongoDB TLS/hostname verification is weakened. JWT access tokens must have `typ` set to `at+jwt` or `JWT`. `/actuator/health` and its readiness/liveness descendants are the only unauthenticated routes and clients should omit certificates for them. Every protected route requires a valid JWT and a certificate trusted by the TLS connector. A missing certificate receives a generic `403` after authentication; a presented untrusted/invalid certificate fails the handshake. Other Actuator endpoints additionally require `OPS_READ`.

The `local` Compose deployment terminates HTTPS with a disposable certificate authority and server certificate generated at stack startup. That material is loopback-development-only and is not a production trust model; its protected routes fail closed. Do not expose it to a shared/public network.

Application responses set the exact API policy `Content-Security-Policy: default-src 'none'; base-uri 'none'; frame-ancestors 'none'` and the configured content-type, frame, referrer, and permissions headers. No browser client or external resource allowlist is defined. Changes to this policy require an explicit review and test update; the security test and local smoke check assert the full CSP value.

## Rotation and compromise response

The application reads keystore/truststore material at startup. Updating mounted files alone does not rotate a running instance.

1. Inventory server certificates, client trust anchors, owners, expiry dates, and dependent clients before rotation.
2. For routine rotation, distribute replacement server/client certificates through the organization's CA and secret manager. When changing a client trust anchor, temporarily include both old and new anchors in the mounted truststore, atomically update the secret, roll every instance, and verify the new certificates.
3. After client migration, remove the old anchor, update the secret, and roll every instance again. Verify a client signed by the retired anchor is rejected.
4. To revoke a compromised client, remove its dedicated issuing CA/trust anchor immediately, distribute the reduced truststore, and roll every instance. If client certificates share a trusted CA, rotate that CA and reissue all affected clients. There is no per-leaf CRL/OCSP integration in this application.
5. For a compromised server key, obtain and deploy a new server key/certificate, revoke the old certificate with its issuer, and roll every instance. Confirm clients reject the retired server identity.
6. Preserve sanitized application security logs and correlate incident timelines using `correlationId`; do not attach raw tokens, certificates, private keys, or unfiltered request data to incident records.

The deployment/identity operator owns trust-anchor generation, client identity lifecycle, secret distribution, rollout/restart, issuer compromise handling, and incident response. Recovery and rotation verification should be performed in a production-like environment before relying on these procedures.

## Local smoke test

The repository's Docker Compose smoke test (`bash tests/e2e-smoke.sh`) confirms public health behavior and fail-closed unauthenticated access in local mode. The health-response CSP check requires exact directive equality; it will fail if directives are duplicated, broadened, or changed without updating reviewed expectations.
