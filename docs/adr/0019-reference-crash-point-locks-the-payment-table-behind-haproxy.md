# ADR-0019: The reference crash point locks the payment table, behind HAProxy

- **Status**: Accepted
- **Date**: 2026-12-01
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #21, M2; invariants 1, 4 and 6

## Context

F1-S6 kills the target after it claimed a key and before it recorded the outcome (ADR-0018), and the study runs it on the reference system as R6. Unlike Apache Fineract®, `java-payment-service` claims the key and saves the payment in one transaction (`CreatePaymentService`): no claim is ever committed on its own, so there is no claim row for a read-only connection to see. Its accounts live in WireMock, so ADR-0018's account-row lock does not apply. Restarting its container also changes its mapped port, which the fault proxy in front of it holds.

## Decision

We will give the reference target a crash point with a table-lock window, and put the service behind HAProxy:

- **Window:** an admin connection the adapter owns holds `LOCK TABLE payment IN SHARE MODE`. The service inserts its claim into `idempotency_key`, then its payment insert blocks, so nothing commits.
- **Claim:** a session blocked by that lock (`pg_blocking_pids`) that holds a granted row-exclusive lock on `idempotency_key`, which only its claim insert takes. It is read from `pg_stat_activity` and `pg_locks` on the admin connection, since a read-only role cannot see other sessions. It is only read and decides no verdict (invariant 1).
- **Kill:** SIGKILL, then the same container is started again; the dead session never commits, so its claim rolls back with its payment when the window closes.
- **Address:** HAProxy, pinned in `versions.lock`, fronts the one service and re-resolves its name through Docker's DNS, so `baseUri()` survives the restart, as for Fineract (ADR-0017).

## Options Considered

- **Option A — table-lock window, behind HAProxy** (chosen): deterministic, and the study's R6 runs on the reference as its protocol says.
- **Option B — no crash point on the reference**: the quickest; F1-S6 refuses the reference, and the study drops R6.
- **Option C — kill on the in-flight transaction, without a window**: no lock, but a race the transaction wins within milliseconds, so most trials would be wasted.

## Consequences

- Integration test: the claim is seen, the service is killed before its payment commits, the ledger shows 0 executions, and the restarted service serves again; every other reference test passes through HAProxy.
- Through the CLI with n = 2: each killed attempt failed, and each same-key retry after the restart was answered 201 with exactly one execution, 18 to 19 s after the first attempt. The study's R6 reads "0 executions and a definitive answer after restart"; the measured behaviour is one execution, made by the retry. Reported to the maintainer, not changed here.
- The share lock also blocks the service's own status updates to earlier payments while it is held; it is held only for one trial's claim and kill.
