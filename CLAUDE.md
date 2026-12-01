# CLAUDE.md — Guidelines for Claude Code in this repository

You are working on **Payment Correctness Kit** (`pck`), a fault-injection test kit that proves whether payment APIs execute each business operation exactly once. Read `README.md` and `docs/PRODUCT.md` before your first change in a session. `docs/PRODUCT.md` is the source of truth for scope, architecture and milestones.

## What matters most

This tool makes claims about other people's payment systems. A wrong verdict is worse than no verdict. Every change must preserve these invariants; if a task conflicts with one, stop and ask.

1. **The oracle never trusts the system under test.** Verdicts come only from the ledger (read-only SQL) compared with the client intent log. Never decide "executed" or "not executed" from an HTTP response.
2. **The intent is logged before the first attempt.** No code path may send an attempt for an intent that is not already in the intent log.
3. **Controls run first.** C0 (negative) and F1-S3 (positive) run before any scenario. If either fails, the run is void and no summary verdicts are produced.
4. **Faults are triggered by commit events**, never by `Thread.sleep` or fixed delays.
5. **Reproducibility.** Every result row carries its seed. Image versions come from `versions.lock`. Result files are written once and never modified.
6. **The core knows no target.** Nothing in `pck-core`, `pck-oracle`, `pck-faults`, `pck-scenarios`, `pck-runner` or `pck-report` may reference Fineract, `java-payment-service` or any other specific system.
7. **Never production.** Never weaken `EnvironmentGuard`, which refuses any target not marked `TEST` or `STAGING`.

## Current scope

Check the current milestone in `docs/PRODUCT.md` §10. **Until M2 is complete, do not add any feature that the Fineract study does not use.** If you think something is needed, write it as an open question in `docs/PRODUCT.md` §12 instead of building it.

## Build and test

```bash
./gradlew build              # compile + unit tests
./gradlew check              # + Spotless, integration tests, controls on the reference target
./gradlew spotlessApply      # format
./gradlew :pck-runner:run --args="controls --target reference"   # CI runs the installed pck the same way
```

Integration tests need Docker. Never mark a task done without running `./gradlew check`, or say explicitly that you could not run it and why.

## Module boundaries

| Module | Allowed dependencies |
| --- | --- |
| `pck-core` | JDK, SLF4J API. Nothing else. |
| `pck-faults` | `pck-core`, Testcontainers, Toxiproxy client |
| `pck-oracle` | `pck-core`, JDBC drivers |
| `pck-scenarios` | `pck-core`, `pck-faults` |
| `pck-runner` | all core modules, picocli; adapters at runtime only, found through `ServiceLoader` (ADR-0009) |
| `pck-report` | `pck-core` |
| `pck-adapter-*` | `pck-core`, `pck-oracle`, Testcontainers, the target database's JDBC driver (plus the target's client library if needed; `generic-rest` may use Jackson YAML) |
| `pck-architecture-tests` | all modules, test scope only; never published |

Adapters never import from other adapters or from core internals (`..internal..` packages). ArchUnit tests in `pck-architecture-tests` enforce this; do not disable or weaken them.

## Code conventions

- Java 21. Use `record` for value types and `sealed` interfaces for closed hierarchies (outcomes, verdicts, faults).
- Root package: `com.codeaiforge.pck`. Module packages: `com.codeaiforge.pck.core`, `.faults`, `.oracle`, `.scenarios`, `.runner`, `.report`, `.adapter.<name>`.
- No Lombok. No field injection. No static mutable state.
- Money is `BigDecimal` with an explicit currency; never `double`.
- Time comes from an injected `Clock`; never call `Instant.now()` directly in domain code.
- Randomness comes from the seeded source passed in; never `new Random()` or `Math.random()`.
- The oracle's JDBC connection is opened read-only (`setReadOnly(true)`) and runs only `SELECT`.
- Public types get Javadoc stating the contract. Comments explain *why*, not *what*.
- Log through SLF4J. Never log full request bodies; they may contain account data.

## Tests

- Unit tests: JUnit 5 + AssertJ, next to the code they test.
- Integration tests: Testcontainers, in `src/integrationTest`.
- Every new scenario needs: a test that it passes on the `reference` target, and a seeded-defect test proving the oracle detects the failure it targets.
- Statistics code (intervals, bounds) needs tests against published reference values.
- Do not delete or weaken a failing test to make a build pass. Report it.

## Commits and pull requests

- Conventional Commits: `feat`, `fix`, `docs`, `test`, `refactor`, `build`, `ci`, `chore`, with module scope, for example `feat(oracle): …`.
- Every commit is signed off (`git commit -s`).
- Every commit you author carries the trailers `AI-Assisted: true` and `AI-Tool: claude-code`.
- One logical change per commit. Update `CHANGELOG.md` under `[Unreleased]` for user-visible changes.
- Never create, move or push a tag, and never publish a release: the maintainer does (CONTRIBUTING.md, Releases). You may prepare the release commit.
- Changes to `pck-oracle`, the statistics code, the controls or the environment guard are **high risk**: say so in the PR description and request human review. Never merge them yourself.

## Documentation

- If you change a scenario, CLI flag, output column or adapter contract, update `README.md` and `docs/PRODUCT.md` in the same change.
- `docs/architecture/overview.md` draws the modules, a run, a trial, each fault and each target in Mermaid, from the classes it names. If you change one of them, update its diagram in the same change. Diagrams are Mermaid, never ASCII art.
- Scenario IDs are stable. Never renumber or reuse an ID.
- Record each decision as an ADR in `docs/adr/`, copied from `0000-template.md`: one decision per ADR, numbered in order, never renumbered. A changed decision gets a new ADR that supersedes the old one.
- Refer to "Apache Fineract®" on first mention in user-facing documents. Never suggest affiliation with the Apache Software Foundation.

## Security

- No secrets in the repository, tests or fixtures. Use environment variables and Testcontainers-generated credentials.
- If a test run reveals behaviour in a third-party system that could let someone move, duplicate or lose funds, do not write it into issues, commits or result files. Stop and tell the maintainer; follow `SECURITY.md`.

## When to stop and ask

- A task would break one of the seven invariants above.
- A task adds a runtime dependency.
- A task is outside the current milestone.
- Results contradict a prediction in the Fineract study's `PROTOCOL.md`. Report them, never "fix" them.
