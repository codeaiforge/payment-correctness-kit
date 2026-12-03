# Changelog

All notable changes to this project are documented here. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project uses [Semantic Versioning](https://semver.org/).

Each milestone of `docs/PRODUCT.md` §10 is released as one version: M1 as `0.1.0`, M2 as `0.2.0`, M3 as `0.3.0`, M4 as `1.0.0`. Until its tag exists, a milestone's changes stay under [Unreleased].

## [Unreleased]

### Added

- `docs/guide/running.md`: running `pck` and reading its results: every command, flag and exit code, the scenarios' events, the result CSV columns, `summary.md` and every `summary.json` field, with a worked example and a CI gate on `summary.json`. The README keeps the quick start and links to it.
- `docs/guide/yaml-targets.md`: the YAML target reference: every key and placeholder, the two queries' contracts, what a Compose file must provide, URL mode, what is refused and why, and the first checks to run on a new target.
- `docs/guide/adapters.md`: writing a code adapter: the `TargetAdapter` contract and the properties it is given, each optional capability and the scenario that needs it, registration through `ServiceLoader`, the rules `pck-architecture-tests` enforces, and how to test an adapter.
- ADR-0031, the v1.0 stability contract: scenario IDs, the CLI, the result files, `summary.json` and the YAML target schema change only with a major version; `summary.md` and the Java API are not part of it. `StableContractTest` and `StableYamlSchemaTest` pin each surface.
- Issue forms for a bug, a new system and a scenario proposal; vulnerabilities, in the kit or in a tested system, are routed to `SECURITY.md` instead of a public issue.
- `.github/workflows/release.yml`: when the maintainer publishes a release, CI builds `pck` from its tag, checks that `pck --version` matches the tag, and attaches `pck-<version>.zip` and its SHA-256; an existing asset is never replaced. The README and the running guide install from it, from v1.0.0.

### Changed

- `summary.json` starts with `schemaVersion`: 1.
- CONTRIBUTING: what `check` needs, a tag message that says what the version delivers, stable scenario IDs, and the adapter guides; SECURITY: reports go through GitHub's private vulnerability reporting, or to `security@codeaiforge.com`, and which versions receive fixes from v1.0.

### Fixed

- `generic-rest`: an executions query ending in a semicolon, or in a `--` comment, broke the commit signal derived from it: the semicolon was refused, and the comment swallowed the condition on the intent. Both are accepted now, as the oracle accepts them (ADR-0027).
- `pck list`, `controls`, `run` and `report` answer `--help` and `--version`; before, only `pck` itself did.

## [0.3.0] - 2026-12-03

M3: any REST system from YAML; a third system, Formance Ledger v2, tested with YAML only.

### Added

- `pck-adapter-generic-rest`: drives a REST system described in YAML only, `pck ... --target generic-rest --config <name>.yaml`; the cell is named after the file, e.g. `formance-ledger-postgres-r1` (ADR-0028). The target's own Compose file starts it through the `docker compose` command, which gets the oracle's read-only user and a password made for the run, and every `versions.lock` image (ADR-0026). The commit signal is the YAML's executions query narrowed to one intent (ADR-0027); an optional `replayedHeader` marks replays as `200-replayed`.
- `pck-adapter-generic-rest`: seeded-defect mode; under `--seeded-defect` every attempt carries a fresh key, as on the reference target, so every YAML target has one. On Formance Ledger v2, F1-S2 is refuted under it.
- CI runs the controls, F1-S1, F1-S2, F1-S4 and the seeded defect on `targets/formance-ledger.yaml` through the installed `pck` on every push; the README lists it as an example target.
- `targets/formance-ledger.yaml`: Formance Ledger v2 on PostgreSQL, described in YAML only; `versions.lock` pins `formance-ledger` (v2.4.18) and `formance-postgres`.
- `pck report` also writes `summary.json`: the same runs and numbers as `summary.md`, for CI gates, with rates and bounds as proportions (`docs/PRODUCT.md` §7).
- `pck-adapter-generic-rest`: `start.url` attaches to a running environment, such as staging, that pck never stops. It requires `--environment TEST` or `STAGING`, with no default; the oracle connects with `PCK_ORACLE_USER` and `PCK_ORACLE_PASSWORD` from pck's environment (ADR-0030).
- `pck controls` and `pck run`: `--environment`; `PRODUCTION` is a usage error, and a target pck starts itself refuses the flag.

### Changed

- The `generic-rest` YAML has no `target` field; it names one currency for its operations, and its balances query returns a `currency` column, as the oracle requires (ADR-0029). The README example is the tested one.
- `pck --target reference` and `--target fineract` refuse `--config`.
- `summary.md`: a Statuses column counts every attempt's outcome as the result files write it, `200-replayed`, `timeout` and `connection-failed` included, not HTTP statuses alone.

## [0.2.0] - 2026-12-02

M2: the Fineract study end to end.

### Added

- `docs/architecture/overview.md`: how the kit works, in Mermaid: modules, a run and a trial end to end, a lost response, a kill between claim and outcome, the targets at run time, and what the verdict trusts. The README's diagram is Mermaid too.
- `pck-adapter-fineract`: drives Apache Fineract® (ADR-0011 to ADR-0015). A target runs one endpoint (loan repayment, savings deposit or savings-to-savings transfer) and creates one fresh account per trial through Fineract's API at start. Every request carries the intent id as its payment detail's `receiptNumber`; the oracle counts the non-reversed ledger rows that carry it, and the commit signal reads the same row, both as a read-only database role. Selected with `--target fineract --endpoint <repayment|deposit|transfer>`.
- `versions.lock`: `fineract`, for now Apache's image of the commit after the study's pinned one (same production code), until the study publishes its own build; `fineract-postgres`, PostgreSQL 16 as the study's protocol names.

- `pck controls` and `pck run`: `--endpoint`, and the cell flags `--db` and `--replicas` on `controls` too (ADR-0016). The cell id is derived from the flags, e.g. `fineract-postgres-r1-deposit`; the adapter is told the endpoint and how many trials the run sends.
- `pck --target fineract` (ADR-0016).
- `pck controls` and `pck run`: `--seeded-defect` runs the target with its idempotency deliberately broken; the cell id ends in `-seeded-defect`, so its results never mix with the cell's (ADR-0024).
- `.github/workflows/fineract.yml`: every Fineract cell (PostgreSQL and MariaDB, 1 and 3 replicas, three endpoints) runs the controls, F1-S1 to F1-S8 and the seeded defect through the installed `pck` at n = 1, on demand and weekly.
- `pck-scenarios`: F1-S8, a recoverable error then a same-key retry (`RecoverableFailure`, ADR-0023); it holds only if every trial executed exactly once after the retry. The Fineract adapter blocks the savings account, or undoes the loan's disbursement, and lists the error code in `idempotency-recoverable-error-codes`. Refused before the controls on a target without such a failure.
- `pck --db mariadb`: Fineract on MariaDB 11.8 (`fineract-mariadb` in `versions.lock`), with Fineract's own server settings, snapshot isolation off (ADR-0022); the oracle reads it as a user with `SELECT` on the tenant only, and the crash point finds the blocked session through InnoDB's lock waits. The reference target refuses `--db mariadb`. MariaDB Connector/J refuses a write inside the oracle's read-only transaction, as PostgreSQL's driver does.
- `pck-adapter-fineract`: seeded-defect mode. With its idempotency bypass enabled before start, the target runs the study's build with the idempotency check removed (`fineract-seeded-defect`, pinned in `versions.lock`); enabling it on a running target is refused. An integration test runs F1-S2 against it, as the study's seeded-defect control does: every retry executes again and the verdict is refuted.
- `pck-scenarios`: F1-S7, the same key as the only request of two batches sent at once, each in one enclosing transaction (`Batch`, ADR-0021); it holds only if every trial executed exactly once, and its verdict lists the statuses the batches were answered with. It runs only on a target with such a batch; on any other it is refused before the controls. The Fineract adapter sends Fineract's Batch API with `enclosingTransaction=true` and records the status of the request inside, not the envelope's.
- `statuses` in the result CSVs: an answer the target marked as served from its idempotency store is written `200-replayed` (`HttpOutcome.replayed`); the Fineract adapter reads Fineract's `x-served-from-cache`, on batches and single requests.
- `pck-scenarios`: F1-S5, a same-key retry after the target purged its processed keys through its own mechanism (`KeyPurge`, ADR-0020); it holds only if no trial executed twice. It runs only on a target with a key purge; on any other it is refused before the controls. The Fineract adapter runs Fineract's "Purge Processed Commands" job on demand, its threshold at 0 days.
- `pck-scenarios`: F1-S6, a kill between claim and outcome through the target's crash point, then same-key retries; it holds only if no trial executed more than once, none was missed, and each got a definitive answer within 60 s. A scenario a target cannot run (no crash point) is refused before the controls (exit 1).
- `pck-adapter-reference`: a crash point (ADR-0019): a share lock on `payment` holds the service between its claim and its commit; the service now sits behind HAProxy, so a restart keeps its address.
- `pck-scenarios`: F1-S4, the same key reused with another payload (twice the amount, same accounts); it holds only if the key executed once, and its verdict counts how the second requests were answered: rejected (4xx), answered 2xx, other.
- `pck-core`: `CrashPoint`, an optional target capability that kills the process holding a claim before its outcome and restarts it (ADR-0018). The Fineract adapter implements it: a row lock on the trial's account holds the business transaction after the claim, and the replica whose session waits on it is killed with SIGKILL and started again.
- `pck --replicas <n>` on Apache Fineract®: n replicas on the shared database behind HAProxy round robin, at every replica level (ADR-0017). `versions.lock` pins `haproxy` (3.2-alpine).

### Changed

- Drift is defined for deposits (the account is credited) and repayments (the loan's outstanding balance falls), as well as transfers.
- `TargetAdapter.operation` may hand out a fresh account on every call (ADR-0014).

## [0.1.0] - 2026-12-01

M1: controls on the reference system.

### Added

- **M1**: both controls pass against `java-payment-service`, in `./gradlew check` and as a CI step through the `pck` CLI; F1-S1 and F1-S2 run against it, and `pck report` summarises the results.
- Repository scaffolding: README, licence, NOTICE, contribution and security policies, product specification, Claude Code guidelines.
- `pck-core`: domain model, intent log and attempt gate, target adapter contract, environment guard, seed derivation, Wilson and rule-of-three statistics, read-only SQL check.
- `pck-faults`: fault model; `FaultProxy`, one Toxiproxy in front of any target; `ToxiproxyFaultInjector` drops responses for `LostResponseAfterCommit` and reports the fault triggered once the commit signal sees the commit (ADR-0008).
- `pck-oracle`: read-only JDBC ledger oracle, each query in a read-only transaction.
- `pck-scenarios`: F1 scenario catalogue (C0, F1-S1 to F1-S8) with C0 and F1-S3 as controls.
- `pck-report`: Markdown summary renderer.
- `pck-runner`: `pck` CLI with `list`; `run` validates its arguments and exits 2 for what is not implemented yet. `TrialLoop` runs a scenario n times with derived seeds and one intent log; `ResultWriter` writes each run's CSV once and leaves it read-only.
- `pck-adapter-fineract`, `pck-adapter-generic-rest`: adapter stubs that refuse production targets; generic-rest loads and validates its YAML configuration.
- `pck-architecture-tests`: ArchUnit rules for module boundaries, seeded randomness, injected time and no `double` in the model.
- CI: build and DCO workflows; Dependabot for Gradle and GitHub Actions.
- `pck-oracle`: `JdbcCommitSignal`, which reports an intent committed once a read-only query sees its row (ADR-0002, ADR-0007).
- `pck-adapter-reference`: runs `java-payment-service` and its dependencies from the images pinned in `versions.lock`; sends payments, reads executions and balances as a read-only database role, signals commits, and has a seeded-defect bypass (ADR-0001 to ADR-0007).
- `versions.lock`: every container image the kit runs, pinned by digest, read through `VersionsLock` in `pck-core`.
- `pck-scenarios`: the controls. C0 (negative) passes only if every trial executed exactly once with zero drift; F1-S3 (positive) passes if at least one trial shows a duplicate after a response lost after commit (ADR-0010). Drift is Σ over accounts of |actual − expected balance change|; every attempt has a 5 s client timeout.
- `pck-runner`: `pck controls --target <name> [--n] [--results]` starts the target behind the fault proxy, runs both controls and writes their results; it exits 3 if either fails, which voids the run. `pck run` runs the controls first. Adapters are found by name through `ServiceLoader` (ADR-0009). The CLI logs warnings only, to stderr.
- `pck-scenarios`: F1-S1, the same key in 50 concurrent attempts; it holds only if no trial executed more than once. `pck run F1-S1` runs it after passing controls and exits 4 if it is refuted.
- `pck-scenarios`: F1-S2, the response lost after commit, then retries with the same key; it holds only if no trial executed more than once and every trial got a definitive answer. Retries follow one policy: up to 5 attempts, exponential backoff from 100 ms with seeded full jitter, stopping at the first definitive answer; the positive control retries the same way.
- `pck-core`: `AttemptOutcome.definitive()` (a 2xx, or a 4xx other than 408, 425 and 429); `TrialResult.timeToDefinitiveAnswer` is empty when no definitive answer arrived within 60 s, and `time_to_answer_ms` is then empty.
- `pck-runner`: `pck report <dir>` judges every result file again, from the file alone and with the rules the run used (`Rule` in `pck-scenarios`), and writes `<dir>/summary.md`: one table per cell and run; a failed or missing control voids every scenario of its run. Result files are only read.
- Build: Gradle 9.9.3, Java 21; SLF4J 2.0.20, Logback 1.6.8, JUnit 6.1.3, AssertJ 3.27.7, ArchUnit 1.5.1, Testcontainers 2.0.5, PostgreSQL JDBC 42.7.15, MariaDB Connector/J 4.0.0, picocli 4.7.7, Jackson 2.23.0, Spotless 8.12.0 with palantir-java-format 2.103.0.

### Changed

- `TargetAdapter.send` takes the endpoint to send to, so attempts can go through the fault proxy (ADR-0008).
- `TrialContext` carries that endpoint to each trial.
- README quick start: builds `pck` with `installDist`; only implemented commands are shown.
- CI uploads test reports and the controls' results on every run, not only on failure.
- `RuleOfThree.upper95` is capped at 1: for n ≤ 3 it returned bounds above 100%.
- `TargetAdapter.operation` supplies a valid operation for the target, so scenarios know no target (ADR-0010).
