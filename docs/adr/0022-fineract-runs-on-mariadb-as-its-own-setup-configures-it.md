# ADR-0022: Fineract runs on MariaDB 11.8 configured as Fineract's own setup configures it

- **Status**: Accepted
- **Date**: 2026-12-02
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #16, M2; invariants 1 and 5

## Context

The Fineract study runs every cell on PostgreSQL 16.x and on MariaDB 11.x (its `PROTOCOL.md` §3), with digests pinned. MariaDB's server settings affect how concurrent writes conflict, which is what several hypotheses measure: from 11.6, `innodb_snapshot_isolation` is on by default, so a transaction that reads a row another has changed since its snapshot fails instead of reading the newer version. Apache Fineract®'s own MariaDB setup at the pinned commit (`config/docker/mariadb/conf.d/mariadb_compat.cnf`, `config/docker/mysql/conf.d/server_collation.cnf`) turns snapshot isolation off and sets utf8mb4 with `utf8mb4_unicode_ci`. The protocol names the major version but no server settings.

## Decision

We will run MariaDB 11.8, the 11.x long-term release, pinned by digest as `fineract-mariadb`, with Fineract's own server settings: `innodb_snapshot_isolation=OFF`, `character-set-server=utf8mb4`, `collation-server=utf8mb4_unicode_ci`. We add `skip-name-resolve`, so a client's host is its address on the target's network, which the crash point matches to a replica. Everything else the adapter does on MariaDB follows from the database, in one `Database` type: Fineract's driver and URL, the oracle's user with `SELECT` on the tenant only, and the crash point's query for the session blocked on its lock (InnoDB's lock waits instead of `pg_blocking_pids`).

## Options Considered

- **Option A — Fineract's own settings** (chosen): measures Fineract as its project runs it on MariaDB; the setting is on record here and in the adapter.
- **Option B — MariaDB's defaults**: snapshot isolation on would make some concurrent requests fail where Fineract's own setup does not, so a difference between the databases could come from a setting Fineract does not use.
- **Option C — MariaDB 12.x, as Fineract's compose file names**: outside the protocol's 11.x.

## Consequences

- The study's protocol should name these settings before `prereg-v1`, since they belong to what is measured.
- MariaDB Connector/J makes the oracle's transaction read-only, as the PostgreSQL driver does: a write hidden in a function called from a `SELECT` is refused with "Cannot execute statement in a READ ONLY transaction" (`MariaDbReadOnlyIT`), even as `root`. The oracle needed no change.
- The commit signal sees commits made while it waits under MariaDB's REPEATABLE READ, because each read rolls back and the next starts a new snapshot.
- InnoDB refreshes its lock-wait views (`INNODB_TRX`, `INNODB_LOCK_WAITS`) only when they were not read for the last 100 ms. Polled every 10 ms, as the claim is, they never changed and the crash point found no claimant; it now polls them every 200 ms, on both databases.
- The reference target stays on PostgreSQL and refuses `--db mariadb`.
