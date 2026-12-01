# ADR-0018: A crash point kills the claimant inside a window the target holds open

- **Status**: Accepted
- **Date**: 2026-12-01
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #15, M2; invariants 4, 5 and 6

## Context

F1-S6 (the study's H6) kills the target's process after it claimed an idempotency key and before it recorded the outcome. On Apache Fineract® the claim commits first and the business transaction follows within milliseconds (ADR-0015); a kill fired on the claim signal takes about 100 ms to land, so without a window most kills would hit a finished operation and test nothing. Killing a process is target-specific: only the adapter knows its containers and replicas. With several replicas (ADR-0017), only the one that claimed may be killed.

## Decision

We will add an optional capability to the target contract, `TargetAdapter.crashPoint(target)`, returning a `CrashPoint`. Before the attempt, `hold(operation)` opens a window; then `awaitClaim` fires on the claim signal, `killClaimant()` kills the process holding the claim, restarts it and returns once it serves again, and `close()` releases the window. Faults that are not on the network stay out of `pck-faults`.

On Fineract:

- **Window:** `SELECT … FOR UPDATE` on the operation's account row (the loan, or the savings account: a transfer's source), on an admin connection the adapter owns. Fineract claims, then its business transaction blocks on that row, so its outcome cannot commit. The oracle's read-only connection is never used for it.
- **Trigger:** the claim, a command row at status 4 whose stored request carries the intent id (the payment detail's `receiptNumber`, ADR-0012). This refines ADR-0015's lookup by key: it also finds a claim made without a client key.
- **Claimant:** the session that waits on the window's lock (`pg_blocking_pids`), waited for as a database event; its client address names the replica.
- **Kill:** SIGKILL, then the same container is started again, and HAProxy, which re-resolves names through Docker's DNS, reports it up. The dead client never sends its commit, so its transaction rolls back once the window closes.

## Options Considered

- **Option A — a row lock opens the window** (chosen): deterministic; the #12 spike held Fineract between claim and outcome in 6 of 6 runs. The fault holds a write-privileged connection, though it only reads and locks.
- **Option B — kill as soon as the claim is seen**: no database lock, but a race; trials whose outcome commits first are wasted, at a rate that varies by machine.
- **Option C — `docker pause` on the claim**: the same race, since the pause also arrives late.

## Consequences

- Integration test: on three replicas, for a repayment and a deposit, the claimant is killed before the outcome, restarted, the ledger shows 0 executions, exactly one replica restarted, and no container is left after close (195 s).
- A restart takes about a minute, so F1-S6 is the slowest scenario per trial.
- `Fault.KillProcessAfterClaim` is not a Toxiproxy fault; the Toxiproxy injector refuses it and names the crash point.
- The reference target's crash point is decided with F1-S6 (#21): its accounts are not in its database, so it needs another window.
