# ADR-0015: On Fineract, the claim is the command row and the commit is the ledger row

- **Status**: Accepted
- **Date**: 2026-12-01
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #12, M2; invariants 1 and 4

## Context

Faults fire on the target's commit, never on a delay (invariant 4). A lost response counts only once the commit is observed (ADR-0008), and F1-S6 kills Fineract after it has **claimed** an idempotency key and before it records the outcome, so it also needs the claim. The reference target reads its committed row (ADR-0002); the study's `PROTOCOL.md` §11 still says "log-triggered".

At the pinned commit, the legacy pipeline writes in two separate transactions:

1. `PortfolioCommandSourceWritePlatformServiceImpl.logCommandSource` is not transactional, and `spring.jpa.open-in-view=false`. `SynchronousCommandProcessingService.executeCommandAttempt` calls `CommandSourceService.saveInitial`, which `saveAndFlush`es the `m_portfolio_command_source` row with `status = 4` (`UNDER_PROCESSING`) and the request's `idempotency_key`: committed on its own.
2. `CommandSourceService.processCommandAndSaveResult` is `@Transactional`: the handler writes the ledger row, and the command row's status becomes `1` (`PROCESSED`), in one transaction, before the response is written.

## Decision

We will read both signals on the oracle's read-only connection, polled as `JdbcCommitSignal` does:

- **Claim:** a `m_portfolio_command_source` row with the attempt's `idempotency_key` and `status = 4`.
- **Commit:** the intent's ledger row, as the oracle counts it (ADR-0012): not reversed, joined to `m_payment_detail` with `receipt_number` = the intent id.

## Options Considered

- **Option A — claim from the command row, commit from the ledger row** (chosen): each signal is the database state the scenario is about; the commit signal is what the oracle counts, as on the reference target; it works without a client key (F1-S3, where Fineract generates the key).
- **Option B — both from the command row** (`status` 4, then 1): one table, and `status = 1` commits with the ledger row. But finding the row needs the key, which a no-key request does not have, and the commit would be read from Fineract's bookkeeping rather than from the ledger.
- **Option C — log lines**: logs are not transactional and can be written before the commit they describe; reading them means scraping container output, and the wording is not a contract.

## Consequences

- **Spike evidence** (`apache/fineract:22eeb26`, the same production code as `a7ba252`, PostgreSQL 18, savings deposit): a second session held a row lock on the savings account, so the business transaction blocked between the two writes. In 6 of 6 runs, a separate connection saw the claim (status 4, 0 ledger rows, response still pending), then, after the lock was released, the commit (1 ledger row, status 1), then the 200 response. No `Thread.sleep` or fixed delay was used. Repayments and transfers go through the same pipeline; #13's integration tests confirm each endpoint.
- The kit has a `CommitSignal` but no claim signal yet: F1-S6 adds one (#15, #21).
- `idempotency_key` is `VARCHAR(50)` on Fineract, below the kit's `KeyPolicy.MAX_KEY_LENGTH` of 63. The Fineract adapter refuses longer keys; the kit's own keys (`pck-` + a UUID) are 40 characters.
- The oracle role needs SELECT on `m_portfolio_command_source`.
- The study's `PROTOCOL.md` §11 changes "log-triggered" to these two database signals (its issue #3).
