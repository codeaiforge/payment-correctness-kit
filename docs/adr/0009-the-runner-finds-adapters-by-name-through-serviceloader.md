# ADR-0009: The runner finds adapters by name through ServiceLoader

- **Status**: Accepted
- **Date**: 2026-12-01
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #5, M1; invariant 6

## Context

`pck controls --target reference` and `pck run … --target <name>` must turn a name into a `TargetAdapter`. The runner may not reference any adapter class: invariant 6, enforced by the ArchUnit rule that nothing but adapters knows adapters. A new system must need one adapter and no change to the core (`docs/PRODUCT.md` §6, rule 6).

## Decision

We will find adapters with the JDK's `ServiceLoader<TargetAdapter>`. Each adapter module lists its class in `META-INF/services/com.codeaiforge.pck.core.target.TargetAdapter`, and the runner picks the one whose `name()` matches `--target`, closing the others. The runner depends on the adapters it ships only at runtime (`runtimeOnly`); an unknown name is a usage error that lists the names found.

## Options Considered

- **Option A — `ServiceLoader`** (chosen): JDK only; the runner never names an adapter class, so the ArchUnit rule holds as is; a new adapter on the classpath is found without touching the runner. Every registered adapter is instantiated to read its name, so constructors must stay cheap; an adapter needs a no-argument constructor.
- **Option B — class name on the command line** (`--target-class`): no registration file, but users type class names, and a typo fails by reflection rather than with a list of known targets.

## Consequences

- `pck-runner` gains `runtimeOnly(project(":pck-adapter-reference"))`, which brings the reference adapter's Testcontainers and JDBC jars onto the CLI's runtime classpath. `CLAUDE.md` and `docs/PRODUCT.md` §5 state it.
- Only `reference` is registered. `fineract` registers when it is implemented (M2). `generic-rest` takes its YAML through its constructor, so it needs a no-argument entry point before it can register (M3).
