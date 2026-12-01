# ADR-0006: Adapters may use Testcontainers and the target database's JDBC driver

- **Status**: Accepted
- **Date**: 2026-12-01
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #2, M1; invariant 6

## Context

The module boundaries allowed an adapter only `pck-core` plus the target's client library. The reference adapter has to start the service, its PostgreSQL, Kafka, schema registry and the WireMock stand-in for the external systems, and read the target's database. Invariant 6 forbids target knowledge in the core modules, so these containers cannot be started anywhere but the adapter.

## Decision

We will allow every adapter to depend on Testcontainers (including its modules, such as Kafka) and on the JDBC driver of its target's database. HTTP calls and token signing use the JDK only.

## Options Considered

- **Option A — allow both in adapters** (chosen): everything about one target stays in its adapter; no new dependency outside adapters.
- **Option B — keep adapters on core only**: container start-up would move into the runner or `pck-faults`, splitting one target's knowledge across modules and pushing target-specific images towards the core, against invariant 6.

## Consequences

- The boundary tables in `CLAUDE.md` and `docs/PRODUCT.md` §5 list the new allowances.
- Adapters ship a container dependency at runtime, as `pck-faults` already does.
- Any further library in an adapter still needs its own decision.
