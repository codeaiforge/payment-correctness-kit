# ADR-0023: F1-S8 fails the payment through the target's own account state, its error listed as recoverable

- **Status**: Accepted
- **Date**: 2026-12-02
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #23, M2; invariants 1, 2, 4 and 6

## Context

F1-S8 asks whether a target releases an idempotency key after an error it treats as recoverable, so a same-key retry executes exactly once (the Fineract study's H8). Apache Fineract® frees the key of a failed command, renaming it `<key>_RE<id>`, when every error code of the failure is listed in its `idempotency-recoverable-error-codes` setting; any other failure is stored under the key and replayed. The setting ships with two client and group activation codes, which no payment raises. The failure must come deterministically and without a delay (invariant 4), and only the target knows how to cause one (invariant 6).

## Decision

We will make the failure an optional target capability, `TargetAdapter.recoverableFailure(target)`, returning a `RecoverableFailure` whose `arm(operation)` puts the target in a state where the operation fails, until the returned handle is closed. F1-S8 arms it, sends the first attempt, closes it, checks in the ledger that the first attempt did not execute (a trial whose first attempt executed stops the run), then retries with the same key under the usual policy. Its event is any execution count other than one; its verdict lists every status seen. On a target without the capability, `pck` refuses F1-S8 before the controls.

Fineract's failure goes through its own API, and its error code is appended to `idempotency-recoverable-error-codes` once per target:

- savings deposit and transfer: the account (a transfer's source) is blocked, then unblocked; Fineract raises `error.msg.saving.account.blocked.transaction.not.allowed`;
- loan repayment: the loan's disbursement is undone, then made again on the same date and amount, so its balance is unchanged; Fineract raises `error.msg.loan.must.be.active.fully.paid.or.overpaid`.

Both codes were read from Fineract's answers, not from its source alone, and are raised while the command is processed, after its key is stored, which is the path H8 is about.

## Options Considered

- **Option A — account state through the API, code listed** (chosen): a real business error, raised where Fineract stores keys, reversible exactly, no delay.
- **Option B — an invalid payload, then a valid one**: the second request is another payload under the same key, which is F1-S4, not a retry.
- **Option C — a database fault (lock timeout, deadlock)**: Fineract's code-based list cannot name it, and timing it would need a delay.

## Consequences

- Through the CLI with n = 2 on each endpoint: every first attempt failed (400 for the loan, 403 for savings), every retry executed exactly once with zero drift, F1-S8 holds as H8 predicts. In an earlier run whose loan error was not listed, Fineract kept the key and replayed the failure (`400-replayed`, 0 executions): the setting is what frees the key.

- The study's protocol should name the two codes and the setting before `prereg-v1`.
- A loan's undone and redone disbursement adds a reversed and a new disbursement row; the oracle counts repayments only, and balances leave reversed rows out, so drift is unaffected.
- The reference service has no recoverable-error list, so F1-S8 does not run on it, as the study does not ask it to.
