Story 0.6 — Establish Database Infrastructure

**Status:** Done - the migration mechanism exists and is verified: MongoInfrastructureInitializer is a versioned, ledger-backed migration runner (schema_migrations collection) that executes automatically at startup, creates all foundation collections listed in this story (transaction, blockchain_transaction, wallet, asset, token, audit_event) plus the operational schemas, applies indexes idempotently, tolerates multi-instance races (duplicate-key tolerant), and fails startup with a sanitized error when the database is unavailable. V2 migration for operational_alerts added 2026-12; verified by MongoInfrastructureInitializerTest (9 tests green).

As a developer,
I want mongoDB configured,
so that transactional and blockchain state can be persisted.

Acceptance Criteria
mongoDB runs locally
Application connects successfully
Database migration framework is configured
Migration executes automatically
Connection failure is handled gracefully
Initial tables
transaction
blockchain_transaction
wallet
asset
token
audit_event

Don't implement the complete domain model yet; this story establishes the infrastructure.