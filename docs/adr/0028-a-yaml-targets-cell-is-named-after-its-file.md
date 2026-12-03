# ADR-0028: A YAML target's cell is named after its file

- **Status**: Accepted
- **Date**: 2026-12-03
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #25, M3; invariant 6; extends ADR-0016

## Context

A cell id starts with the target (ADR-0016), so that results of different systems never mix. Every YAML target runs through one adapter, `generic-rest`; named after the adapter, two systems would write to the same cell. The runner must not read the YAML: it knows no target (invariant 6).

## Decision

We will name a YAML target's cell after its file: `pck ... --target generic-rest --config targets/my-psp.yaml` writes to `my-psp-<db>-r<replicas>`. The file name must be lower-case letters, digits and hyphens, ending in `.yaml` or `.yml`. The YAML has no name field of its own. The other adapters refuse `--config`.

## Options Considered

- **Option A — the file's name** (chosen): the runner names the cell without reading the file, and the name cannot disagree with anything.
- **Option B — a `target:` field in the YAML**: the runner would have to read the adapter's file format, or the adapter tell the runner its name through a new contract method.
- **Option C — `generic-rest-<file>`**: longer ids that say how a system was driven rather than which system it is.

## Consequences

- Renaming a YAML file starts a new cell; results under the old name stay where they are.
- Two files with one name in different directories share a cell; keep target files in one directory.
