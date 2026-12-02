# ADR-0025: Fineract replicas start one at a time

- **Status**: Accepted
- **Date**: 2026-12-02
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #24, M2; supersedes the start order in ADR-0017

## Context

ADR-0017 starts the first Fineract replica, which migrates the tenant, then the others together. In the M2 gate's workflow, a `fineract-postgres-r3-repayment` target failed to start: every replica takes Liquibase's changelog lock at startup, even on a migrated schema, and two replicas taking it at the same moment on PostgreSQL failed one of them with "could not serialize access due to concurrent update". The replica exited, and that `pck` call could not run. It happened in some calls of the cell and not others.

## Decision

We will start every replica one after another, each once the previous one answers its health check. Everything else in ADR-0017 stands.

## Options Considered

- **Option A — one at a time** (chosen): no two replicas take the lock together; a three-replica target takes about a minute longer to start.
- **Option B — together, retrying a replica that exits**: as fast when it works, but a start that depends on retries is a flaky start, and the retry hides which replica failed and why.
- **Option C — disable Liquibase on the later replicas**: Fineract's configuration at the pinned commit would differ between replicas of one cell.

## Consequences

- Start-up of a three-replica cell is slower, which adds to every `pck` call on it; the study's run time grows accordingly.
- The start order changes nothing that is measured: trials begin only once every replica and HAProxy are up.
