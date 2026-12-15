# Security policy — MCP server generator

This document covers the Python MCP server package in this directory
(`mcp-server/`, package `mcp-server`/`recon-server`). For the Java platform's
security boundary see `../docs/security.md`; for deployment TLS operations see
`../deployment/SECURITY.md`; for the threat model this server is hardened
against see `../docs/security/threat-model-epic-08.md`.

## Supported versions

Only the latest commit on the repository's main branch is supported with
security fixes. There are no versioned releases yet; when releases begin, the
most recent minor release line will receive fixes and this table will be
updated.

| Version | Supported |
| --- | --- |
| main branch | Yes |
| anything older | No |

## Reporting a vulnerability

Do not open a public issue for security reports.

1. Email the maintainers through the contact recorded in the repository
   organization profile, or use the private vulnerability-reporting channel
   of the hosting platform (GitHub: "Report a vulnerability" under the
   Security tab) when available.
2. Include the affected spec/input class, a minimal reproducer, and the
   impact you believe is possible. Do not include real credentials, private
   keys, or production data in the report.
3. Expect acknowledgement within 5 business days. Valid reports are triaged
   as: fix in progress, mitigation documented, or accepted risk with a
   recorded rationale in `../docs/security/threat-model-epic-08.md`.

## Security posture summary

The server converts untrusted OpenAPI documents into executable tool
surfaces, so the ingest, generation, and execution boundaries are hardened
by default:

- HTTPS-only spec fetching with host allowlisting, post-DNS private/loopback
  IP blocking re-checked per redirect hop, bounded redirects, streamed byte
  caps, and optional SHA-256 pinning (`MCP_SPEC_*` settings).
- Parser ceilings on `$ref` depth, resolved nodes, document nesting, and
  operation/schema counts; regex patterns pass a catastrophic-backtracking
  guard before use.
- Credentials resolve only from environment variables or mounted secret
  files, are held as `SecretStr`, and are never logged or rendered into
  tool surfaces or error messages.
- Authorization policy is deny-by-default for write operations with
  constant-time confirmation-token comparison.
- Inbound authentication middleware is available for the HTTP transport
  (`MCP_REQUIRE_INBOUND_AUTH=true`); `/health/*` stays open for probes.
- `MCP_SECURITY_STRICT=true` converts every insecure-configuration warning
  into a startup failure.

## Dependency and vulnerability scanning

- `pip-audit` runs in CI against the pinned dependency set
  (`pyproject.toml`/`uv.lock`); untriaged findings fail the build.
- Ruff security rules (`S`) are enforced; every suppression carries a
  justification comment.
- Vulnerability findings require a documented disposition: fix, pin bump,
  or accepted-risk note recorded in the threat model.

## Operational guidance

- Prefer `MCP_SECURITY_STRICT=true` outside local development.
- Pin remote specs with `MCP_SPEC_SHA256` whenever the upstream is not
  fully trusted.
- Keep `MCP_SPEC_BLOCK_PRIVATE_IPS` at its secure default for URL sources.
- Mount credential files with restrictive permissions; the server warns at
  startup when `*_FILE` secrets are group- or world-readable.
