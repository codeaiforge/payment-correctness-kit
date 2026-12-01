# ADR-0010: The adapter supplies the operation a scenario sends

- **Status**: Accepted; amended by ADR-0014 (an adapter may hand out a fresh account per operation)
- **Date**: 2026-12-01
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #5, M1; invariants 1 and 6

## Context

The controls (#5) are the first scenarios that send real operations. An operation needs accounts the target knows and an amount and currency it accepts. Scenarios live in `pck-scenarios` and may not know any target (invariant 6), and the reference target's stand-in account system knows only two accounts.

## Decision

We will add `Operation operation(TargetHandle target, IntentId intentId)` to `TargetAdapter`: a valid operation for that target, carrying the given intent id. Scenarios draw the intent id from the trial's seed and take everything else from the adapter. The reference adapter returns a transfer of 1.00 EUR from `ACC-10001` to `ACC-20001`.

## Options Considered

- **Option A — the adapter supplies it** (chosen): the adapter already knows its target's accounts; no new CLI surface; one more method every adapter implements.
- **Option B — `TargetConfig` properties set from `--property` flags**: keeps the contract as is, but every user must know a target's accounts before the first run, and the runner grows flags that only some targets read.

## Consequences

- Every adapter implements `operation`; the `fineract` and `generic-rest` stubs throw until their milestone. `generic-rest` will likely read the accounts from its YAML (M3).
- Drift is measured on the operation's account, against the one execution the intent log implies. It is defined for transfers only until another operation kind is needed (M2).
- Scenarios that need several accounts or amounts (F2, later) will need a richer method; that is a new ADR when it comes.
