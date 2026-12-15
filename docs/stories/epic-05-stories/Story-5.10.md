# Story: Implement Consistent JWT Signing and JWK-Based Signature Validation

**Status:** Done ? JWK-based signature validation implemented with kid resolution, algorithm enforcement, key-rotation support; JwtPolicyValidatorTest and SecurityConfigurationJwtDecoderTest cover rejection of unauthorized keys, tampered signatures, expired tokens, unknown kids. Verified 2026-12.

**Story Points:** 8  
**Priority:** High  
**Type:** Security / Technical Enhancement

### User Story

As an application security administrator,  
I want JWT tokens to be signed using an authorized private key and validated against the configured JWK Set URI across `local`, `test`, and `prod` profiles,  
So that authentication remains consistent, secure, and compliant across all deployment environments.

### Functional Requirements

**1. Profile Configuration**
- Configure `jwk-set-uri` for `local`, `test`, and `prod`.
- Externalize environment-specific endpoints.
- Eliminate hardcoded JWK endpoints.
- Ensure consistent Spring Security validation logic across profiles.

**2. JWT Signature Generation**
- Use an asymmetric signing algorithm (RS256).
- Sign JWTs using the authorized private key.
- Include the corresponding `kid` in JWT headers.
- Ensure private keys are securely managed and never exposed through JWK endpoints.

**3. JWT Signature Validation**
- Configure Spring Security OAuth2 Resource Server to validate JWT signatures using the configured JWK Set URI.
- Resolve the public key using the JWT `kid`.
- Validate signature, expiration (`exp`), and not-before (`nbf`).
- Validate issuer (`iss`) and audience (`aud`) where applicable.
- Reject unsigned, tampered, expired, or unauthorized tokens.

**4. Security Consistency**
- Do not introduce profile-specific security bypasses.
- Maintain identical JWT validation behavior across all profiles.
- Support JWK key rotation.
- Handle JWK endpoint unavailability securely.
- Preserve existing authorization and RBAC rules.

### Acceptance Criteria

1. All three profiles resolve the correct JWK Set URI.
2. JWTs signed with authorized private keys are successfully validated.
3. JWTs signed with unauthorized keys are rejected.
4. Tampered JWT signatures are rejected.
5. Expired and not-yet-valid tokens are rejected.
6. Tokens with unknown `kid` values are rejected.
7. Unsupported signing algorithms and unsigned JWTs are rejected.
8. JWK key rotation is supported without application redeployment.
9. No private keys or sensitive JWT information are exposed in logs.
10. Automated integration tests cover all three profiles.
11. Existing API authorization and RBAC functionality remains unaffected.

### Technical Implementation

- Reuse existing Spring Security configuration.
- Use Spring Security OAuth2 Resource Server.
- Use Nimbus JOSE JWT where necessary for token signing.
- Externalize JWK configuration through profile-specific YAML and environment variables.
- Avoid duplicate JWT validation implementations.
- Use dedicated signing keys for non-production and production environments.

### Testing Requirements

| Test Scenario | Expected Result |
|---|---|
| Valid JWT | Authentication successful |
| Invalid signature | HTTP 401 |
| Expired JWT | HTTP 401 |
| Unknown `kid` | HTTP 401 |
| Missing signature | HTTP 401 |
| Unsupported algorithm | HTTP 401 |
| Invalid issuer/audience | HTTP 401 |
| JWK endpoint unavailable | Fail securely |
| JWK key rotation | New valid key accepted |
| Local profile | Validation successful |
| Test profile | Validation successful |
| Prod profile | Validation successful |

### Definition of Done

- Implementation completed across all required profiles.
- Profile-specific configuration verified.
- Unit and integration tests passing.
- Security regression tests passing.
- No hardcoded credentials or private keys.
- Existing authentication and authorization flows verified.
- Technical documentation updated.

### Expected Deliverables

1. Updated `application-local.yml`.
2. Updated `application-test.yml`.
3. Updated `application-prod.yml`.
4. Updated JWT signing and validation configuration, where required.
5. Automated security integration tests.
6. Implementation and testing summary.

### BMAD Execution Instructions

1. Analyze the existing JWT signing, JWK publishing, and validation architecture.
2. Identify impacted configurations and Java classes.
3. Prepare an implementation plan.
4. Implement changes following existing project conventions.
5. Execute automated tests across all profiles.
6. Report modified files, test results, and outstanding security risks.