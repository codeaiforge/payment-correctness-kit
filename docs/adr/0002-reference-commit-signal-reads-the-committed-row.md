# ADR-0002: The reference target's commit signal reads the committed payment row

- **Status**: Accepted
- **Date**: 2026-12-01
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #1, #2, #3, M1; invariants 1 and 4

## Context

Faults fire on the target's commit event, never on `Thread.sleep` or a fixed delay (invariant 4), so the reference adapter needs a `CommitSignal`. On `codeaiforge/java-payment-service`, creating a payment (ADR-0001) writes no outbox and no audit row; those follow status changes. Its log line `Payment {id} created` carries only the payment id, which the client never learns when the response is lost.

## Decision

We will implement `awaitCommit(id, timeout)` by re-reading, on the oracle's own read-only connection, whether a `payment` row with `reference = id` is visible, until it is or the timeout passes. A row visible to another connection has been committed, so the signal cannot fire early.

This reading of invariant 4 was accepted by the maintainer: the fault never depends on timing. The lost-response fault (#3) holds the response back, and a trial counts as "lost after commit" only once the signal has observed the committed row. The pause between two reads decides only how soon a commit is noticed, never whether the fault hits a committed operation.

## Options Considered

- **Option A — read the committed row** (chosen): no change to the target, read-only, works on PostgreSQL and MariaDB alike and carries over to other targets with a ledger row per operation.
- **Option B — a trigger with `LISTEN`/`NOTIFY`**: pushes the signal without re-reading, but the kit writes DDL into the target's database, and it is PostgreSQL-only (M2 adds MariaDB).
- **Option C — the log line**: carries the payment id, not the intent; mapping one to the other needs the database anyway, and container log delivery is neither ordered nor bounded.
- **Option D — the outbox or the audit table**: neither is written when a payment is created.
- **Option E — change `java-payment-service`**: changes the system under test for the tool's sake, and would not carry over to Apache Fineract®.

## Consequences

- Spike against `a235e02` started with its own `docker compose --profile app` (rate limits raised): in 20 of 20 creates, all 201, the row was visible to a separate read-only session before the response arrived; 14.9 / 17.0 / 213.3 ms after sending (min / median / max) against 16.7 / 19.1 / 392.8 ms for the response. The watcher re-read without any sleep. The session refused `DELETE` (`cannot execute DELETE in a read-only transaction`).
- The signal shares the oracle's read-only connection rules; it never writes.
- Every read is one query against the target's database, so the interval between reads must stay modest under 3,000-trial runs; #2 sets it.
- Other targets choose their own signal (Apache Fineract® in M2), recorded in their own ADR.
