# ADR-0027: A generic-rest commit is the executions query narrowed to one intent

- **Status**: Accepted
- **Date**: 2026-12-03
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #25, M3; invariants 1, 4; ADR-0002

## Context

Faults fire on the target's commit (invariant 4), so every target needs a commit signal. The reference and Fineract adapters read the committed row with a query of their own (ADR-0002, ADR-0015). A YAML target already gives the query the oracle counts executions with.

## Decision

We will derive the commit signal from the executions query: `SELECT 1 FROM (<executions>\n) pck_e WHERE CAST(pck_e.intent_id AS CHAR(36)) = ? AND pck_e.executions > 0`, read on the oracle's read-only connection. An intent has committed once the oracle would count it as executed.

## Options Considered

- **Option A — derive it from the executions query** (chosen): nothing more to write, and the signal and the verdict cannot disagree about what a commit is; each read evaluates the whole query, which costs more on a large ledger.
- **Option B — a separate `commit` query in the YAML**: cheaper on a large ledger, but one more query a user can get subtly wrong.

## Consequences

- The executions query must be a subquery the databases accept, with a column named `intent_id`. A trailing semicolon is dropped and a trailing comment ends on its own line before the query is wrapped, so both stay allowed as the oracle allows them (corrected 2026-12-03; the decision is unchanged).
- The cast lets a UUID column and a text column both match the intent id; it works on PostgreSQL and MariaDB.
- A `commit` query can be added later for a target whose ledger makes this slow, without changing this default.
