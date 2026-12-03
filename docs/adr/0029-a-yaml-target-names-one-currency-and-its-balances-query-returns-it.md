# ADR-0029: A YAML target names one currency, and its balances query returns it

- **Status**: Accepted
- **Date**: 2026-12-03
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #26, M3; invariant 1; `docs/PRODUCT.md` §12

## Context

The oracle reads balances with a currency per account and computes drift in money, never in bare numbers. The README's YAML example had a balances query without a `currency` column, and no currency for its operations. §12 asked whether to add the column, or let the YAML declare one currency for the whole target.

## Decision

We will do both, each where it belongs: `operation.currency` names the currency of the operations the kit sends, and the balances query returns `account_id`, `balance` and `currency`, as the oracle's contract already requires. A query over a single-currency ledger returns the currency as a constant, as `targets/formance-ledger.yaml` does.

## Options Considered

- **Option A — both** (chosen): the oracle keeps one contract for every target, and every balance states its currency rather than having it assumed.
- **Option B — one currency for the target, the column optional**: shorter queries, but a special case in the oracle, and a multi-currency ledger read as if it had one currency.

## Consequences

- The README example and every YAML target return a `currency` column.
