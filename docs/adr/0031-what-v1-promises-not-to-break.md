# ADR-0031: What v1.0 promises not to break

- **Status**: Accepted
- **Date**: 2026-12-03
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #35, M4; invariant 5

## Context

Until v1.0 the README says APIs, scenario IDs and report formats may change. Users will soon depend on the kit in scripts, CI gates and stored results, and the Fineract study pins it by tag. v1.0 must say what it promises, so a user knows what a minor version cannot break, and so the kit cannot break it by accident.

## Decision

From v1.0, these are the stable contract. A change that removes, renames or changes the meaning of any of them needs a major version and a new ADR; an addition, such as a new optional flag, field or key, does not:

1. **Scenario IDs and their meaning**: `C0` and `F1-S1` to `F1-S8`, which are controls, and each scenario's event. IDs are never renumbered or reused.
2. **The CLI**: the commands `list`, `controls`, `run` and `report`, their flags and defaults, the cell id format `<target>-<db>-r<replicas>[-<endpoint>][-seeded-defect]`, and the exit codes 0 (holds), 1 (usage), 2 (not implemented), 3 (controls failed, void) and 4 (refuted).
3. **Result files**: the path `<results>/<scenario>/<cell>/<run>.csv`, the run label `yyyyMMdd'T'HHmmss'Z'`, the columns `intent_id,attempts,statuses,executions,drift,time_to_answer_ms,seed` in that order, the status labels (an HTTP status, `<status>-replayed`, `timeout`, `connection-failed`), the drift format `<amount> <currency>`, and the seed derivation.
4. **`summary.json`**: its fields and their meaning, under `schemaVersion` 1. A new field keeps the version; any other change raises it.
5. **The YAML target schema**: its keys, its body placeholders, the variables a Compose file is given (`PCK_ORACLE_USER`, `PCK_ORACLE_PASSWORD`, `PCK_IMAGE_<NAME>`), and the environment variables URL mode reads.

These are not part of the contract, and may change in a minor version:

- `summary.md`'s layout and every verdict's evidence text: they are written for people. Scripts read `summary.json`.
- The Java API, `TargetAdapter` included: adapters live in this repository and change with it. If adapters outside it are supported later, that will need its own ADR.
- Log output.

Each stable surface is pinned by a test that fails on any change to it: `StableContractTest` (exit codes, commands and options, scenario IDs, result files, run labels, `schemaVersion`), `StableYamlSchemaTest` (YAML keys, Compose variables), `SeedsTest` (seed derivation) and `ReportTest`'s `summary.json` fixture.

## Options Considered

- **Option A — a named contract, pinned by tests** (chosen): users know what they can rely on, and an accidental break fails the build instead of reaching a release.
- **Option B — semantic versioning without a list**: "public API" is undefined for a CLI tool, so every change would be argued case by case.
- **Option C — everything stable, `summary.md` and the Java API included**: freezes text written for people, and the adapter API before any adapter outside the repository exists.

## Consequences

- From v1.0, a change to a pinned surface needs a major version; the failing test says which surface.
- `summary.json` carries `schemaVersion` 1, so a CI gate can refuse a document it does not understand.
- The README's pre-alpha warning ends at v1.0 (#36).
