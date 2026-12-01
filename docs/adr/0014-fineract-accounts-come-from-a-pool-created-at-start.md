# ADR-0014: On Fineract, each trial takes a fresh account from a pool created at start

- **Status**: Accepted
- **Date**: 2026-12-01
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #11, M2; invariants 1 and 5

## Context

The study runs each trial "on a fresh account balance" (`PROTOCOL.md` §8), so drift is exact and one trial's duplicate cannot change the next trial's conditions: a loan repaid twice too often would eventually be overpaid and closed. A Fineract account takes several calls to exist: a client, a product, then a loan submitted, approved and disbursed, or a savings account approved and activated. ADR-0010 states that `operation` returns equal operations for equal arguments, which a fresh account per call breaks.

## Decision

We will create the run's accounts through Fineract's API when the target starts, before the controls: one account per trial the run will need, told to the adapter through its `TargetConfig`. `operation(target, intentId)` hands out the next unused account and fails when the pool is exhausted. Setup calls are not attempts: they carry no intent and appear in no result.

This supersedes, for adapters that hand out accounts, ADR-0010's "two calls with the same arguments return equal operations": an operation is now fixed when it is logged, which the intent log already records.

## Options Considered

- **Option A — a pool created at start** (chosen): setup is outside every trial, uses Fineract's own logic, and fails before the run starts rather than in the middle. Start-up takes longer with n.
- **Option B — one account per trial, created inside the trial**: the same accounts, but setup time and setup failures land inside the trial loop.
- **Option C — accounts inserted by `data/seed.sql`**: fastest, but loan schedules and accounting rows written by hand bypass Fineract's logic, and every cell size needs its own seed.

## Consequences

- The runner tells the adapter how many trials a run needs (controls plus scenario); `TargetAdapter.operation`'s contract changes, and its Javadoc and `docs/PRODUCT.md` §5 say so (#13).
- The study's `data/seed.sql` holds only what the pool needs once: the products, the payment type and the office. Its README is updated.
- A large n means a long start-up; it is measured in #13.
