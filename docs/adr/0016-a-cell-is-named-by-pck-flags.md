# ADR-0016: A cell is named by pck's flags, not by a configuration file

- **Status**: Accepted
- **Date**: 2026-12-01
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #18, M2; invariant 5

## Context

The Fineract study's `PROTOCOL.md` §9 runs `pck controls|run … --config cells/<cell>.yaml`, and its `cells/README.md` says a cell sets the target, database, replicas, client timeout, retry policy and n per scenario. `pck` has flags (`--target`, `--db`, `--replicas`, `--n`) and no `--config`. Since ADR-0013, a Fineract cell also names its endpoint, and since ADR-0014 the Fineract target must know at start how many trials the run sends. The timeout and retry policy are fixed in the kit (`PRODUCT.md` §6, rule 8), and a cell must not change them silently.

## Decision

We will keep flags. `pck controls` and `pck run` share the cell flags `--target`, `--db`, `--replicas` and `--endpoint`, so the controls always run on the cell their scenario runs on. The cell id is derived from them: `<target>-<db>-r<replicas>`, then `-<endpoint>` when one is given, for example `fineract-postgres-r1-repayment`. The runner tells the adapter, through `TargetConfig`, the endpoint and `trials`, the number of operations the run will ask for: `n` for each control, plus `n` for the scenario. An adapter refuses what it cannot honour before starting anything (the reference target refuses an endpoint), and `pck` reports that as a usage error.

The timeout and retry policy stay out of the command line, so no cell can change them. The study's `cells/` hold the exact commands, and its §9 runs them.

## Options Considered

- **Option A — flags, with `--endpoint`** (chosen): no new dependency and nothing to parse; the cell id follows from the command, and each results commit in the study already records its exact command.
- **Option B — `--config` as a Java properties file**: standard library only, with unknown keys refused; but a second way to say what flags say, and the study's cells change format anyway.
- **Option C — `--config` as YAML, as the study drafted**: the study's format unchanged, but Jackson YAML becomes a runtime dependency of `pck-runner`, which `CLAUDE.md` allows only in `generic-rest`.

## Consequences

- The Fineract adapter is registered for `ServiceLoader` and reached as `--target fineract --endpoint <repayment|deposit|transfer>`; `pck-runner` depends on it at runtime only, as on the reference adapter (ADR-0009).
- The Fineract property for the pool size is `trials`, not `accounts`: the runner states how many operations it will ask for, and the adapter decides what that means for its accounts.
- The study changes `PROTOCOL.md` §9 and `cells/` to the commands before `prereg-v1` (its issue #7).
