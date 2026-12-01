# ADR-0001: One reference-target operation is one payment creation, identified by its reference

- **Status**: Accepted
- **Date**: 2026-12-01
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #1, #2, M1; invariant 1

## Context

The oracle must count how many times each intent executed, from the ledger alone (invariant 1), so every operation the kit sends to `codeaiforge/java-payment-service` (at `a235e02`) must leave rows that name its `intent_id`. What the target offers:

- `POST /payments` claims the `Idempotency-Key` and inserts the `payment` row in one transaction, then answers 201. A retry with the same key and payload replays the stored payment.
- Money moves only on a separate `POST /payments/{id}/execute`, keyed by the payment id and guarded by its status, not by an idempotency key.
- `payment.reference` is free text supplied by the client, up to 140 characters; an intent id is 36.

## Decision

We will treat one `POST /payments`, with `reference` set to the `intent_id`, as one business operation, and count its executions as the `payment` rows carrying that reference, whatever their status:

```sql
SELECT reference AS intent_id, count(*) AS executions FROM payment GROUP BY reference
```

The execute step is out of scope for M1.

## Options Considered

- **Option A — create only, executions = payment rows by reference** (chosen): the call the idempotency key protects; a second row is the duplicate charge waiting to happen. Needs no stand-in payment system per trial.
- **Option B — create then execute, executions = COMPLETED payments by reference**: closer to money actually moving, but every trial depends on the stand-in payment system, and the lost-response fault has to choose between two calls.

## Consequences

- The F1 scenarios exercise the target's idempotency layer exactly where it applies.
- A duplicate is visible as soon as the second row commits, without executing anything.
- Whether `execute` is exactly-once under faults is not measured on this target; that would be its own scenario, outside M1.
- Rows whose reference is not an intent id are ignored by the oracle, so the kit can share the database with other data.
- Running the target, for #2:
  - The service's own tests run in-process (Spring with Testcontainers for PostgreSQL and Kafka, WireMock for the external systems) and cannot serve as the kit's harness, which treats the target as a black box. The adapter runs the service's image with PostgreSQL, Kafka, the schema registry and WireMock as containers, each pinned by digest in `versions.lock`.
  - The service allows 10 payments per minute per customer; the spike got HTTP 429 on the eleventh. The adapter raises `PAYMENT_RATELIMIT_PAYMENTSPERMINUTE` and `PAYMENT_RATELIMIT_REQUESTSPERSECOND` for the test environment; a 429 in a run means the setting was lost, not that the target misbehaved.
  - Requests carry an HS256 token for a customer that holds the source account (`CUST-1001` holds `ACC-10001` in the stand-in data). The signing secret is generated per run and passed to the container, never committed.
