# ADR-0020: F1-S5 runs only where the target purges its own keys, through its own mechanism

- **Status**: Accepted
- **Date**: 2026-12-01
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #20, M2; invariants 1, 4 and 6

## Context

F1-S5 retries a key after the target has forgotten it; the Fineract study's H5 predicts Apache Fineract® then executes again. `docs/PRODUCT.md` §12 asked whether F1-S5 should run by default, since it needs control of the target's purge job or its clock. Fineract ships a "Purge Processed Commands" job, inactive, with a `purge-processed-commands-older-than-days` threshold of 30 days, disabled (the study's `docs/code-reading.md` §5); the job deletes processed command rows, and with them the stored keys. The reference service has no key expiry or purge, and the study runs H5 on Fineract only.

## Decision

We will make the purge an optional target capability, `TargetAdapter.keyPurge(target)`, returning a `KeyPurge` whose `purge(intent, timeout)` runs the target's own purge and returns once the intent's stored key is gone. F1-S5 runs only on a target that has one; on any other, `pck` refuses the scenario before the controls (a usage error, exit 1), so it is never reported as holding where it did not run.

Fineract's purge enables the threshold setting at 0 days through its configuration API, once per target, then runs the job on demand (`POST /jobs/{id}?command=executeJob`), and waits until the intent's command row is gone, read on the oracle's read-only connection. No clock moves and nothing is written to the database by the kit.

## Options Considered

- **Option A — the target's own purge, as an optional capability** (chosen): the measured behaviour is the target's real purge; a target without one is reported as not run.
- **Option B — move the clock past the threshold**: works on any target with a purge by age, but changes time for everything else the target does, and the kit's time comes from an injected clock it does not control inside the target.
- **Option C — delete the key rows directly**: simple, but the kit would write to the target's database and measure its own deletion rather than the target's purge.

## Consequences

- Spike against Fineract (the production code of the pinned commit): the setting accepted 0, the job answered 202, the command row was gone at the first read afterwards, and a same-key retry executed again (2 executions).
- Through the CLI with n = 2 on a repayment cell: every late retry executed again, F1-S5 refuted, which is the study's H5 prediction.
- A threshold of 0 purges every processed command of the tenant, not only the trial's; the purge runs only inside F1-S5 runs, and each run starts a fresh target.
- `docs/PRODUCT.md` §12's question is resolved: F1-S5 is not a default anything; it runs where a purge exists.
