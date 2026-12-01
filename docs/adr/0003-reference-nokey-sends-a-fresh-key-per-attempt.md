# ADR-0003: On the reference target, KeyPolicy.NoKey sends a fresh key on every attempt

- **Status**: Accepted
- **Date**: 2026-12-01
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #1, #2, #5, M1; invariant 3

## Context

The positive control F1-S3 ("no key, response lost after commit, retry") must produce duplicates, or every run is void (invariant 3). `codeaiforge/java-payment-service` refuses a request without an `Idempotency-Key` header with 400 and creates nothing.

## Decision

We will send `KeyPolicy.NoKey` attempts with a fresh key on every attempt, drawn from the trial's seeded generator: what a client does when it does not reuse its key.

## Options Considered

- **Option A — fresh key per attempt** (chosen): the server sees each retry as a new request, so a retry after a lost response creates a second payment; reproducible from the seed.
- **Option B — omit the header**: the service answers 400, so F1-S3 never sees a duplicate and every run on this target is void.

## Consequences

- Spike: a retry with a fresh key answered 201 and left two rows for the intent, which the executions query (ADR-0001) counts.
- "No key" means "no key reuse" on this target; reports for the reference target say so.
- The same mechanism is the candidate idempotency bypass for seeded-defect tests, since the service has no switch to turn its check off: while bypassed, every attempt gets a fresh key. #2 confirms it or proposes a new ADR.
