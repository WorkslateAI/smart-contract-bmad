# Story: Implement GetAccessToken REST API

**Status:** Done ? AccessTokenApi/AccessTokenFacade with AccessTokenRequest/Response implement the token endpoint; AccessTokenRateLimitTest verifies abuse protection. Verified 2026-12.

**Story Points:** 8  
**Priority:** High  
**Story Type:** Backend Development / Security  
**Assigned Role:** Senior Software Developer

## 1. User Story

As an authorized application client,  
I want to invoke a `getAccessToken` REST API that internally generates and returns a cryptographically signed JWT access token,  
So that downstream services can securely authenticate and authorize API requests using a valid access token.

## 2. API Specification

**Endpoint:** `POST /api/v1/auth/getAccessToken`

**Content-Type:** `application/json`

**Request:**
```json
{
  "clientId": "application-client",
  "grantType": "client_credentials"
}
```

**Successful Response (200 OK):**
```json
{
  "access_token": "<signed-jwt>",
  "token_type": "Bearer",
  "expires_in": 259200
}
```

Use the existing authentication contract if one is already established. Do not introduce unnecessary request fields or expose client secrets in request payloads.

## 3. Functional Requirements

### FR1: REST API Implementation
- Implement `POST /api/auth/getAccessToken`.
- Follow existing Controller-Service-Repository architectural conventions.
- Use request and response DTOs.
- Apply request validation.
- Return appropriate HTTP status codes.
- Implement centralized exception handling.

### FR2: Internal Token Generation
The REST controller must delegate token generation to an internal service.

Implement or reuse a dedicated component such as `AccessTokenService`.

The internal mechanism must:
1. Use JwtTokenUtility to generate the token using the authorized private key and generateToken method.
2. Validate the requesting client's identity and credentials.
3. Verify that the client is authorized to obtain an access token.
4. Generate JWT claims using the application's existing security conventions.
5. Set appropriate `iss`, `sub`, `iat`, `exp`, and `jti` claims.
6. Include authorized roles/scopes where applicable.
7. Sign the JWT using the authorized private signing key.
8. Include the corresponding `kid` in the JWT header.
9. Return the generated signed JWT.

Do not generate unsigned tokens or use hardcoded signing keys.

### FR3: Cryptographic Signing

- Use asymmetric signing (RS256), unless the existing identity provider mandates another approved algorithm.
- Use the existing private-key management mechanism.
- Ensure the signing key corresponds to the public key published through the configured JWK Set URI.
- Never expose private keys through REST APIs, logs, or configuration responses.
- Ensure generated JWTs contain the correct signing algorithm and key identifier.

### FR4: JWK Integration

- Ensure generated JWTs can be validated against the configured JWK Set URI.
- Verify that the JWK Set publishes the corresponding public key.
- Ensure `kid` resolution works correctly.
- Support signing-key rotation.
- Never use the JWK Set URI as a substitute for private-key signing.

### FR5: Environment Profiles

Support all application profiles:

- `local`
- `test`
- `prod`

Requirements:

- Use profile-specific configuration.
- Externalize signing and JWK configuration.
- Use dedicated test signing keys.
- Ensure production private keys are securely managed.
- Maintain consistent token-generation and validation logic across profiles.
- Do not introduce profile-specific authentication bypasses.

### FR6: Security

- Authenticate and authorize clients before issuing tokens.
- Prevent unauthorized token generation.
- Validate requested scopes against client permissions.
- Enforce token expiration.
- Avoid logging access tokens or sensitive credentials.
- Apply appropriate rate limiting if supported by the existing architecture.
- Do not expose sensitive internal exception details.

## 4. Acceptance Criteria

| ID | Acceptance Criteria |
|---|---|
| AC01 | REST endpoint successfully generates an access token for an authorized client. |
| AC02 | Unauthorized clients cannot obtain access tokens. |
| AC03 | Generated JWT contains the required claims. |
| AC04 | JWT is signed using the authorized private key. |
| AC05 | JWT header contains the correct `kid`. |
| AC06 | Generated JWT signature validates against the configured JWK Set URI. |
| AC07 | Expired tokens are rejected by the resource server. |
| AC08 | Token generation works across local, test, and prod profiles. |
| AC09 | Invalid requests return appropriate HTTP responses. |
| AC10 | Private keys, credentials, and generated tokens are not exposed in logs. |
| AC11 | Existing authentication and authorization functionality remains unaffected. |
| AC12 | Automated unit and integration tests cover successful and unsuccessful scenarios. |

## 5. Technical Design Expectations

Follow the existing project architecture and prefer the following component separation:

- `AccessTokenController` – REST endpoint.
- `AccessTokenService` – Internal token-generation orchestration.
- `ClientAuthenticationService` – Client authentication and authorization.
- `JwtTokenProvider` – JWT claims construction and cryptographic signing.
- `SigningKeyProvider` – Secure private-key retrieval.
- `SecurityConfiguration` – Spring Security integration.

These are logical responsibilities, not mandatory new classes. Reuse existing components wherever possible.

## 6. Testing Requirements

Implement automated tests for:

1. Successful access token generation.
2. Invalid client credentials.
3. Unauthorized client.
4. Invalid grant type.
5. Invalid or unauthorized scopes.
6. JWT signature verification.
7. JWK public-key resolution.
8. Expired JWT.
9. Unknown `kid`.
10. Signing-key rotation.
11. Profile-specific configuration.
12. JWK endpoint unavailable.

Verify that a generated token can successfully authenticate against a protected application endpoint.

## 7. Definition of Done

- REST endpoint implemented and documented.
- Internal JWT generation mechanism implemented or reused.
- Cryptographic signing verified.
- JWK-based signature validation verified.
- All three application profiles supported.
- Unit and integration tests passing.
- Security regression tests passing.
- Existing API contracts preserved.
- OpenAPI/Swagger documentation updated.

## 8. BMAD Instructions for Senior Software Developer

Act as a Senior Software Developer with expertise in Java, Spring Boot, Spring Security, OAuth2, JWT, and enterprise application security.

Before implementation:

1. Inspect the existing Spring Boot application architecture.
2. Identify existing JWT generation, signing, and validation components.
3. Identify the current JWK Set URI configuration.
4. Review existing Keycloak/OAuth2 integration, if present.
5. Identify existing client authentication and authorization mechanisms.
6. Determine whether JWT issuance should be delegated to an existing authorization server or implemented internally.

Implementation constraints:

- Do not duplicate existing JWT-generation functionality.
- Do not introduce unnecessary architectural layers.
- Follow SOLID principles and existing coding standards.
- Reuse existing exception handling and logging conventions.
- Maintain backward compatibility.
- Do not weaken existing security controls.
- Avoid introducing new dependencies unless technically justified.

### Expected BMAD Deliverables

1. Technical implementation plan.
2. Impacted classes and configuration files.
3. REST API implementation.
4. Internal JWT generation and signing implementation.
5. Updated profile-specific configurations.
6. Unit and integration tests.
7. OpenAPI documentation.
8. Implementation summary with test execution results and outstanding risks.

**Implementation must be based on the existing application architecture, not assumptions or a greenfield redesign.**