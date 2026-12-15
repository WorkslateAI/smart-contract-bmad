Story 0.8 — Establish Local Blockchain Network

**Status:** Done ? local EVM chain available via the anvil service in compose plus the Hardhat toolchain at repo root; RPC endpoints documented in deployment/README.md. Verified 2026-12.

As a blockchain developer,
I want a local EVM-compatible blockchain,
so that smart contracts can be developed and tested without a public network.

Target
Application
│
▼
Web3j
│
▼
Local EVM
│
▼
Smart Contracts

For example:

Besu / Hardhat
Acceptance Criteria
Local blockchain starts
RPC endpoint is available
Chain ID is configurable
Test accounts are available
Blocks can be generated
Application can connect through RPC