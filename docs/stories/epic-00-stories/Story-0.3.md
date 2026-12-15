Story 0.3 — Create Gradle Java Project

**Status:** Done ? multi-module Gradle build (settings.gradle, build-logic, modules/*) compiles; unit-test framework configured and exercised in CI. Verified 2026-12.

As a developer,
I want a Gradle-based Java project,
so that dependencies and builds are consistently managed.

Acceptance Criteria
Gradle wrapper is committed
Java version is defined
build.gradle exists
settings.gradle exists
Project compiles successfully
Unit test framework is configured
Target Structure
modules/contracts/src/
├── main/
│   └── java/
│       └── ai/generalcontracts/startup/
│           └── GeneralContractApplication.java
│
└── test/
└── java/

Example dependency categories
Spring Boot
Spring Web
Spring Validation
Spring Actuator
Spring Data
mongoDB
Kafka
JUnit
Mockito
Testcontainers