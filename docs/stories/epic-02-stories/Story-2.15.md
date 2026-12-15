# Story 2.15 — Implement audit trail, monitoring, and alerts

**Status:** Done - alert delivery gap closed 2026-12. `OperationalAlert`/`OperationalAlertRepository` provide append-only durable alerts deduplicated per (instructionId, alertType) through a unique index; `TransferAlertService` raises deduplicated alerts and delivers them through sinks with failure isolation; `LoggingAlertSink` (always-on) and `WebhookAlertSink` (configured via `app.transfer.alerts.webhook-url`, bounded timeout, never throws) implement delivery channels; `StuckTransferDetector` sweeps non-terminal instructions past the configured threshold (`app.transfer.alerts.stuck-threshold-minutes`); `TransferLifecycleService` raises alerts on signal statuses (workflow failure, screening timeout, unknown transaction, reconciliation mismatch) alongside the existing audit path. Verified by TransferAlertServiceTest (8), WebhookAlertSinkTest (4, includes sensitive-material redaction), StuckTransferDetectorTest (4) - 16/16 green plus the full domain-service suite without regressions. The open retention/SLA decision below remains an operations-policy decision, not an implementation gap.

**Story Points:** 5

As a compliance operations team,
I want correlated audit records and operational signals for transfer processing,
so that decisions, failures, and workflow health can be investigated without exposing secrets.

## Acceptance Criteria

- Material instruction transitions, screening requests and decisions, transaction references, reconciliation outcomes, and terminal results are traceable by instruction ID.
- Audit records preserve the actor/provider, timestamp, correlation identifiers, policy/version context, and outcome needed to explain each decision.
- Audit records are append-only or otherwise protected from unauthorized alteration, and duplicate delivery does not create misleading duplicate decisions.
- Operational signals expose configured workflow failures, screening timeouts, stuck transfers, unknown transactions, and reconciliation mismatches.
- Logs and audit payloads minimize identity data and never expose private keys, credentials, or signing material.
- Access to sensitive audit and administrative data follows the existing authentication, authorization, and audit controls.
- Automated tests verify event correlation, sensitive-data redaction, and signals for representative failure paths.

## Open Decisions

- Confirm audit retention, access policy, append-only storage guarantee, alert destinations, and operational service-level thresholds.

## Dependencies

- Stories 2.3, 2.7, 2.8, 2.12, and 2.13 must provide the lifecycle, decision, and transaction events to observe.

## References

- Epic — [Wallet-Based Token Movement](../../epics/epic-02-wallet.md), BR-010, Non-Functional Requirements, Security Requirements, FR-011, AC-015
