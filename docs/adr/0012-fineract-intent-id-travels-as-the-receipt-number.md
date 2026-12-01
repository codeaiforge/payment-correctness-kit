# ADR-0012: On Fineract, the intent id travels as the payment detail's receipt number

- **Status**: Accepted
- **Date**: 2026-12-01
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #11, M2; invariant 1

## Context

The oracle counts executions per intent from the ledger alone (invariant 1, study `PROTOCOL.md` §4), so every request must carry the intent id into the row it creates, through a field that cannot itself stop a duplicate. On Fineract at the pinned commit:

- `externalId` is UNIQUE on `m_loan_transaction` and on `m_savings_account_transaction` (`uk_m_sat_external_id`). Using it would let the database reject the second execution and hide exactly what the study measures. The transfer endpoint drops it silently.
- The payment detail fields (`receiptNumber` and others) are stored in `m_payment_detail`, which has only non-unique search indexes and no uniqueness check in Java. Each request writes its own row, linked from the ledger row by `payment_detail_id`, on all three endpoints. A row is written only when `paymentTypeId` is sent; the deposit endpoint requires it anyway.

## Decision

We will send `paymentTypeId: 1` (the seeded "Money Transfer" type) and `receiptNumber: <intent id>` with every request. An execution is a ledger row, not reversed, whose payment detail carries the intent id:

| Endpoint | Ledger row counted |
| --- | --- |
| Loan repayment | `m_loan_transaction`, `transaction_type_enum = 2`, `is_reversed = false` |
| Savings deposit | `m_savings_account_transaction`, `transaction_type_enum = 1`, `is_reversed = false` |
| Account transfer | `m_account_transfer_transaction`, `is_reversed = false` (one per transfer; its withdrawal and deposit rows are not counted again) |

each joined to `m_payment_detail` on `payment_detail_id`, grouped by `receipt_number`.

## Options Considered

- **Option A — `receiptNumber`** (chosen): one carrier for all three endpoints; no constraint; a 36-character UUID fits its 50-character limit. Every request also sends a payment type, which the deposit endpoint requires in any case.
- **Option B — `note`, and `transferDescription` for transfers**: no constraint either, but two carriers, stored in two places (`m_note` joined by text, and the transfer row), and a required field on transfers that would otherwise describe the transfer.
- **Option C — `externalId`**: rejected; see Context.

## Consequences

- The oracle's queries join through `m_payment_detail`; the adapter's oracle role needs SELECT on it and on the three ledger tables.
- A request whose payment detail is missing would execute without a countable row. The adapter's integration tests check that every sent request produces a payment detail row (#13).
- The study's `docs/code-reading.md` should record the carrier and why `externalId` was rejected.
