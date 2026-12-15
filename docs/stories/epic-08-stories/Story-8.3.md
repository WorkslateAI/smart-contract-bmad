# Story 8.3 — Bound spec parsing and $ref resolution

**Status:** Done ? parsing/guards.py and resolver enforce configurable $ref depth, resolved-node, doc-depth, and operation/schema ceilings raising typed SpecLoadError; circular refs yield x-circular-ref markers; test_parser.py covers circular and nested resolution. Verified 2026-12.

**Story Points:** 3

As a platform engineer,
I want the parser and `$ref` resolver to enforce depth and node-count ceilings,
so that a hostile spec cannot crash the server with recursion or force pathological memory use before the tool surface is even built.

## Acceptance Criteria

- `RefResolver.resolve` enforces a configurable maximum `$ref` chain depth and a maximum number of resolved nodes; exceeding either raises `SpecLoadError` (never `RecursionError`, never silent truncation).
- Document/schema nesting depth is capped (default 64) at parse time in `SpecParser`; deeper structures raise `SpecLoadError`.
- A spec whose resolved model exceeds a configured operation/schema count ceiling is rejected.
- Circular `$ref` handling (existing `x-circular-ref` marker) is preserved and still resolves within the new bounds.
- Hostile fixtures — deep `$ref` chains, self-referential webs, deeply nested `properties`/`allOf` towers — all terminate in `SpecLoadError` within bounded time and memory.
- Limits are `MCP_*`-configurable with secure defaults.

## Dependencies

- Story 8.1 (threat model ranks parser DoS as the top spec-author risk).

## References

- Epic — [OWASP Security Hardening — Dynamic MCP Server](../../epics/epic-08-OWASP-Security.md), §2.2 Boundary B, AC-02; A04 Insecure Design
