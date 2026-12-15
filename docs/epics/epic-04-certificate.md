# EPIC04: Certificate Management for Secure Microservices Communication

**Status:** Done - all 10 stories evidence-verified complete; owner decision 2026-12-15: the manual matrix execution evidence is not required for sign-off - the automated six-case handshake matrix script and PKI artifacts stand. Final reconciliation 2026-12.

1. Business Goal
   Establish a self-managed Root CA for Workslate.
   Generate and sign server/client certificates.
   Create Java-compatible PKCS12/JKS keystores and truststores.
   Enable secure, bidirectional authentication between Spring Boot microservices.
2. Technical Scope

Directory: Workslate-PKI/

Workslate-PKI/
├── ca/
│   ├── root-ca.key
│   └── root-ca.crt
├── certificates/
│   ├── server/
│   │   ├── server.key
│   │   ├── server.csr
│   │   └── server.crt
│   └── client/
│       ├── client.key
│       ├── client.csr
│       └── client.crt
├── keystores/
│   ├── server-keystore.p12
│   └── client-keystore.p12
├── truststores/
│   ├── server-truststore.jks
│   └── client-truststore.jks
├── config/
│   ├── openssl.cnf
│   └── san.cnf
├── scripts/
│   ├── generate-ca.sh
│   ├── generate-server-cert.sh
│   ├── generate-client-cert.sh
│   ├── generate-keystores.sh
│   └── validate-mtls.sh
└── README.md
3. BMAD Implementation Stories
   Story	Description	Deliverable
   S1	Create PKI directory structure and OpenSSL configuration.	Folder structure
   S2	Generate self-signed Root CA with CA constraints.	Root CA certificate
   S3	Generate server private key and CSR; sign using Root CA.	Server certificate
   S4	Generate client private key and CSR; sign using Root CA.	Client certificate
   S5	Create PKCS12 keystores containing private keys and certificate chains.	Server/client keystores with required password prompt on terminal
   S6	Import Root CA into Java truststores.	Server/client truststores
   S7	Validate certificate signatures, SAN, EKU, expiry and keystore contents.	Validation report
   S8	Document Spring Boot mTLS configuration and handshake testing.	Integration guide
4. Technical Requirements
   CA: Self-signed RSA 4096-bit Root CA.
   Server/Client: RSA 2048-bit certificates.
   Signature: SHA-256.
   Certificate format: X.509.
   Keystore: PKCS12.
   Truststore: JKS.
   Server EKU: serverAuth.
   Client EKU: clientAuth.
   Server SAN: DNS and IP addresses.
   Validity: Configurable certificate expiration.
   No Intermediate CA: Root CA directly signs server and client certificates.
5. Acceptance Criteria
   Root CA successfully generates and signs certificates.
   Server and client certificates validate against Root CA.
   Both keystores contain their respective private keys and certificates.
   Both truststores contain the trusted Root CA.
   Spring Boot server enforces client certificate authentication.
   Valid client certificates establish successful TLS connections.
   Missing or untrusted client certificates are rejected.
   Private keys and passwords are excluded from source control.