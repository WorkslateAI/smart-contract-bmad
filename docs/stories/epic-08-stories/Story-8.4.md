# Story 8.4 — Constrain dynamic model generation

**Status:** Done ? spec patterns pass the catastrophic-backtracking guard before StringConstraints construction; constraint magnitudes clamp to MCP_* ceilings; test_parser.py verifies the guard accepts benign production patterns and rejects nested quantifiers. Verified 2026-12.

**Story Points:** 3

As a platform engineer,
I want spec-supplied `pattern` regexes and constraint magnitudes vetted before they become Pydantic constraints on generated argument models,
so that a hostile spec cannot plant catastrophic-backtracking regexes (ReDoS) or force pathological allocations through `maxLength`/`maxItems`/`enum` extremes.

## Acceptance Criteria

- Every spec-declared `pattern` passes a catastrophic-backtracking check at parse/model-build time; unsafe patterns are rejected with `SpecLoadError` before any `StringConstraints` is built. Common safe patterns (the fixture set) still pass.
- `maxLength`, `minLength`, `maxItems`, `maxProperties`, `min/maxProperties`, numeric `minimum`/`maximum`, and `enum` cardinality are clamped to `MCP_*`-configurable ceilings; out-of-range values are rejected rather than silently coerced.
- Model nesting depth during `build_argument_spec` respects the Story 8.3 depth cap — no recursion crash on a maximally nested body schema.
- Generated model names remain collision-safe: two distinct inline schemas cannot produce the same model name and silently merge fields.
- Tests cover: known-bad regex fixtures rejected, benign patterns accepted, oversized magnitudes rejected, deep nesting bounded, and name-collision determinism.

## Dependencies

- Story 8.3 (provides the depth cap machinery this story reuses).

## References

- Epic — [OWASP Security Hardening — Dynamic MCP Server](../../epics/epic-08-OWASP-Security.md), §2.2 Boundary B, AC-02; A03 Injection, A04 Insecure Design
