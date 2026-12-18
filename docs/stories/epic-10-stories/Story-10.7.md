# Story 10.7 — Implement Stage 5 AI Insights: Financial Insights and Exception Explanations

**Story Points:** 8
**Status:** Revised — new acceptance criteria (marked †) are not yet evidence-verified; original scope was Done 2026-12-15.

> Stage numbering note: AI insights are the automatic portion of Stage 5 in the revised epic; human review and approval is the manual portion (Story 10.8).

As an accountant,
I want AI-generated explanations and insights for reconciliation exceptions,
so that investigation of unmatched and anomalous transactions is accelerated.

## Acceptance Criteria

- Insight generation runs automatically inside the one-shot reconcile run as part of Stage 5 — it is internal, never exposed as an MCP tool. †
- Insight generation accepts reconciliation results and returns natural-language exception explanations.
- Insights cover unmatched items, duplicates, timing differences, and unusual amount patterns.
- AI outputs are clearly labeled as advisory — deterministic reconciliation results remain authoritative.
- Explanations cite the underlying transaction data they are derived from.
- AI-generated content is persisted for audit alongside the reconciliation run.
- Insight generation never mutates reconciliation results or journal entries.
- Only Stage 5 AI-generated text may vary between runs; Stages 1–4 remain deterministic. †
- Unit tests verify labeling, citation, and non-mutation guarantees.

## Dependencies

- Story 10.5 — deterministic reconciliation.

## References

- Epic — [Intelligent Accounting Reconciliation MCP Platform](../../epics/epic-10-reconciliation.md), Objective 8
