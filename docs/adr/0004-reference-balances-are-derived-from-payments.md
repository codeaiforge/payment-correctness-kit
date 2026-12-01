# ADR-0004: Reference-target balances are derived from its payments

- **Status**: Accepted
- **Date**: 2026-12-01
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #1, #2, #5, M1; invariant 1

## Context

`LedgerOracle.balances()` is the source of ledger drift, and C0 requires zero drift. `codeaiforge/java-payment-service` keeps no balances: accounts live in an external account system (WireMock in its environment).

## Decision

We will derive balances per account and currency from payments not `CANCELLED` or `FAILED`, incoming minus outgoing:

```sql
SELECT account_id, sum(delta) AS balance, currency FROM (
  SELECT source_account_id AS account_id, currency, -amount AS delta
    FROM payment WHERE status NOT IN ('CANCELLED', 'FAILED')
  UNION ALL
  SELECT destination_account_id, currency, amount
    FROM payment WHERE status NOT IN ('CANCELLED', 'FAILED')
) d GROUP BY account_id, currency
```

## Options Considered

- **Option A — derive from payments** (chosen): one read-only query on the same table; drift is the difference from what the intent log implies, so a duplicate payment shows as drift.
- **Option B — no balances on this target**: drift is always zero, and C0's "zero drift" check becomes vacuous here.

## Consequences

- Spike: the query returned the source account's debit and the destination's credit, equal and opposite.
- Drift on this target measures obligations recorded by the service, not money moved by the external payment system.
- The query returns the `currency` column `JdbcLedgerOracle` requires.
