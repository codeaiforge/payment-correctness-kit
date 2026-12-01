# ADR-0007: Adapters use pck-oracle for every read-only database access

- **Status**: Accepted
- **Date**: 2026-12-01
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #2, M1; invariants 1 and 4

## Context

`TargetAdapter.oracle()` returns a `LedgerOracle`, and the commit signal (ADR-0002) reads the target's database on the oracle's read-only connection. `JdbcLedgerOracle` lives in `pck-oracle`, which adapters were not allowed to use, so each adapter would have needed its own read-only JDBC code.

## Decision

We will let adapters depend on `pck-oracle`, and keep all read-only database code there: `JdbcLedgerOracle` for executions and balances, and a new `JdbcCommitSignal`, a parameterised read-only query that reports whether a row for an intent is visible. Adapters supply the SQL and the `DataSource`.

## Options Considered

- **Option A — adapters use `pck-oracle`** (chosen): no cycle (`pck-oracle` depends only on `pck-core`); one high-risk module holds every read-only query path, reviewed once; Apache Fineract® reuses `JdbcCommitSignal` in M2.
- **Option B — change the adapter contract**: adapters return a `DataSource` and SQL, and the runner builds the oracle and the signal. Adapters stay on core only, but `TargetAdapter` changes (README and PRODUCT.md with it), and the runner gains wiring before #4 and #5 define it.

## Consequences

- `pck-oracle` gains `JdbcCommitSignal`; as part of the oracle it is high risk and needs human review.
- The boundary tables in `CLAUDE.md` and `docs/PRODUCT.md` §5 list `pck-oracle` for adapters; the architecture rules already allow it, since they only forbid the core modules from depending on adapters.
- An adapter never opens a writable connection for the oracle or the signal.
