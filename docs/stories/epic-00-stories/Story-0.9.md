Story 0.9 — Create Solidity Project

**Status:** Done ? Hardhat project with Solidity contracts compiles and its tests run in the CI pipeline. Verified 2026-12.

As a smart-contract developer,
I want an independently buildable Solidity project,
so that contracts can be developed and tested separately from the Java application.

Structure
smart-contract/

├── src/
│   ├── Token.sol
│   ├── Compliance.sol
│   └── Settlement.sol
│
├── test/
├── script/
├── interfaces/
└── README.md
Acceptance Criteria
Solidity compiler configured
Contract compilation succeeds
Contract test framework configured
Sample contract deploys locally