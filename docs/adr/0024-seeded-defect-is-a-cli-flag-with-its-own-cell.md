# ADR-0024: The seeded defect is a `pck` flag, and its results go to a cell of their own

- **Status**: Accepted
- **Date**: 2026-12-02
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #24, M2; invariants 3 and 5

## Context

The Fineract study's seeded-defect control runs H2 against a build with the idempotency check removed and requires the kit to report duplicates (its `PROTOCOL.md` §7). The study runs everything through `pck` (§9), and the M2 gate runs every Fineract cell through the installed `pck` in CI. Until now the seeded defect was reachable only from Java (`TargetAdapter.idempotencyBypass()`), and nothing kept its results apart from the cell's real ones: a refuted F1-S2 under the defect, written to `results/F1-S2/fineract-postgres-r1-deposit/`, would read as a real finding.

## Decision

We will add `--seeded-defect` to `pck controls` and `pck run`. It enables the adapter's idempotency bypass before the target starts, since Fineract's defect is a separate image chosen at start (#14), and appends `-seeded-defect` to the cell id, so its results are written, read and reported as a cell of their own. The controls still run first: C0 and F1-S3 do not depend on the key being honoured, so they pass under the defect, and a void run stays void. An adapter without a bypass refuses the flag (exit 1).

## Options Considered

- **Option A — a flag, its own cell** (chosen): reachable the way the study runs everything; its results can never be mistaken for the cell's.
- **Option B — a separate command, such as `pck seeded-defect`**: a second way to name a cell, outside ADR-0016's flags.
- **Option C — the flag without a cell suffix, the run label marking it**: a reader of `results/<scenario>/<cell>/` would have to open every file to tell real results from seeded ones.

## Consequences

- The study's seeded-defect control is one command: `pck run F1-S2 <cell flags> --seeded-defect --n <n>`; `cells/README.md` can list it.
- `pck report` needs no change: a seeded-defect cell is reported as any other, under its own id.
