# ADR-0013: On Fineract, the endpoint is part of the cell

- **Status**: Accepted
- **Date**: 2026-12-01
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #11, M2; invariant 5

## Context

The study measures three endpoints (`PROTOCOL.md` §3): `POST /loans/{id}/transactions?command=repayment`, `POST /savingsaccounts/{id}/transactions?command=deposit` and `POST /accounttransfers`. `TargetAdapter.operation` returns one operation per intent (ADR-0010), so something must say which endpoint a trial uses. The protocol does not.

## Decision

We will make the endpoint part of the cell. A Fineract cell runs one endpoint for every trial, its controls included, and its id names it: `fineract-<db>-r<replicas>-<endpoint>`, with `<endpoint>` one of `repayment`, `deposit`, `transfer`, for example `fineract-postgres-r1-repayment`. The adapter reads the endpoint from its `TargetConfig` and maps it to `OperationKind.REPAYMENT`, `DEPOSIT` or `TRANSFER` (savings to savings).

## Options Considered

- **Option A — the endpoint in the cell** (chosen): each cell holds one condition, results per endpoint stay apart, and the controls prove the harness on the endpoint the cell measures. Three times the cells.
- **Option B — rotate endpoints by seed within a cell**: the same number of cells, but each mixes three endpoints, so a defect in one is diluted in the cell's rate.
- **Option C — one endpoint for every hypothesis**: simplest, but narrows the study below the three endpoints §3 names.

## Consequences

- The study's cells and `PROTOCOL.md` name the endpoint dimension; a §12 amendment before `prereg-v1` records it. Sample sizes in §8 apply per cell, so per endpoint.
- `pck run` takes the endpoint for Fineract targets; how (a flag or the cell configuration file) is #18.
- The kit's drift is defined for transfers only (ADR-0010); M2 defines the expected balance change of a repayment and a deposit.
