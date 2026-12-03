# Payment Correctness Kit — Product Specification

| | |
| --- | --- |
| **Repository** | `codeaiforge/payment-correctness-kit` |
| **Maven coordinates** | `com.codeaiforge:payment-correctness-kit` (modules `com.codeaiforge:pck-*`) |
| **CLI** | `pck` |
| **Owner** | Dimitris Sofianos, CodeAIForge |
| **Licence** | Apache License 2.0 (decided) |
| **Status** | v0.1 specification — built alongside the Apache Fineract® study, its first user |
| **Related** | `codeaiforge/idempotency-study-fineract` (`PROTOCOL.md`), CodeAIForge Payment-Services Scorecard, Readiness Assessment |

---

## 1. Problem

Payment APIs are retried when calls time out. Teams believe their retries are safe because they send idempotency keys, but almost nobody tests what happens when a response is lost after commit, when replicas race on the same key, or when the process dies mid-transaction. Unit tests and happy-path integration tests never reach these states. The first real test is usually a production incident followed by manual reconciliation.

## 2. Product

A test kit that runs a catalogue of failure scenarios against any payment system and reports, with numbers, whether money was moved exactly once. The verdict comes from the system's ledger, compared with the client's intent log, never from API responses.

**Positioning line:** *Prove your payments stay correct when things fail.*

**What sets it apart:** general chaos-engineering tools (Chaos Mesh, Gremlin) break infrastructure but cannot tell whether money was doubled or lost. Distributed-database testers (Jepsen) target databases, not payment APIs. This kit is payment-specific and ledger-aware.

## 3. Users

| User | Job to be done |
| --- | --- |
| CodeAIForge consultant (first user) | Run the catalogue on a client system during a Readiness Assessment and produce evidence-backed findings |
| Engineering team at a fintech, PSP or bank | Keep the scenarios in CI as a regression gate |
| Open-source maintainers (Apache Fineract® first) | Use the scenarios as end-to-end tests for their idempotency layer |

## 4. Scenario families

| Family | Question | Version |
| --- | --- | --- |
| **F1 Retries and idempotency** | Does a retried operation execute exactly once? | v1.0 |
| F2 Concurrent balance updates | Can parallel debits overdraw or lose an update? | v1.1 |
| F3 Events and outbox | Is every committed operation published exactly once, none lost? | v1.2 |
| F4 Unknown outcomes downstream | When a PSP or scheme times out, does the system reach a definite, reconcilable state? | v1.3 |

**F1 catalogue (v1.0):**

| ID | Scenario | Role |
| --- | --- | --- |
| C0 | No fault, same key, single attempt | Negative control |
| F1-S1 | Same key, N concurrent attempts | |
| F1-S2 | Same key, response lost after commit, retry | |
| F1-S3 | No key, response lost after commit, retry | Positive control |
| F1-S4 | Same key, different payload | |
| F1-S5 | Same key after key-store expiry or purge | |
| F1-S6 | Process killed between claim and outcome | |
| F1-S7 | Same key in concurrent batches | |
| F1-S8 | Recoverable error, then retry with the same key | |

Scenario IDs are stable: once released, an ID is never reused for a different scenario.

## 5. Architecture

Gradle (Kotlin DSL) multi-module build, Java 21.

| Module | Responsibility | May depend on |
| --- | --- | --- |
| `pck-core` | Domain model (intent, attempt, execution, trial, verdict), `TargetAdapter` and `Scenario` interfaces, statistics | JDK only (+ SLF4J API) |
| `pck-faults` | Fault injection: Toxiproxy (lost or delayed responses), container kill (crash), HAProxy (replicas); commit-event triggers | `pck-core`, Testcontainers, Toxiproxy client |
| `pck-oracle` | Read-only JDBC oracle: duplicates, missed executions, ledger drift | `pck-core`, JDBC drivers |
| `pck-scenarios` | F1 catalogue and controls | `pck-core`, `pck-faults` |
| `pck-runner` | CLI (`pck`), run orchestration, seeds, raw CSV output | all above, picocli; adapters at runtime only (ADR-0009) |
| `pck-report` | `summary.md`, `summary.json`, intervals | `pck-core` |
| `pck-adapter-reference` | Adapter for `codeaiforge/java-payment-service` | `pck-core`, `pck-oracle`, Testcontainers, JDBC driver |
| `pck-adapter-fineract` | Adapter for Apache Fineract® (ADR-0011 to ADR-0014) | `pck-core`, `pck-oracle`, Testcontainers, JDBC drivers |
| `pck-adapter-generic-rest` | YAML-configured REST adapter, started from the target's Compose file (ADR-0026 to ADR-0029) | `pck-core`, `pck-oracle`, Jackson YAML, JDBC drivers |
| `pck-architecture-tests` | ArchUnit rules enforcing these boundaries (test-only, not published) | all modules (test scope) |

**Target adapter contract** (`pck-core`):

1. `start()` — bring the system up (Compose) or attach to a URL; expose the commit-event signal used by fault triggers.
2. `operation(intentId)` — a valid operation for this target, with accounts it knows and an amount it accepts; scenarios know no target, so they take their operations from here (ADR-0010).
3. `send(endpoint, Operation, KeyPolicy)` — submit one business operation to `endpoint`: the target's own base URI, or the fault proxy in front of it (ADR-0008); return the raw HTTP outcome.
4. `oracle()` — read-only queries returning executions per `intent_id` and balances per account.
5. `bypassIdempotency()` (optional) — enables seeded-defect mode. The reference and generic-rest adapters switch on a running target (a fresh key per attempt); the Fineract adapter starts the study's build with the idempotency check removed (`fineract-seeded-defect` in `versions.lock`), so it is enabled before the target starts and refused after.
6. `crashPoint()` (optional) — kills the process that claimed an operation, before its outcome, inside a window the target holds open, then restarts it (ADR-0018).
7. `keyPurge()` (optional) — makes the target forget its processed keys through its own purge, for F1-S5 (ADR-0020).
8. `batch()` (optional) — sends an operation as the only request of a batch the target runs in one enclosing transaction, and returns the status the target gave that request, for F1-S7 (ADR-0021).
9. `recoverableFailure()` (optional) — makes an operation fail with an error the target lists as recoverable, through its own API, until released, for F1-S8 (ADR-0023).

**The Fineract adapter** drives Apache Fineract® at the study's pinned commit, from images the study repository builds and `versions.lock` pins by digest (ADR-0011). One cell runs one of three endpoints, named in its id: loan repayment, savings deposit or account transfer (ADR-0013). Every request carries the intent id as its payment detail's `receiptNumber`, never as `externalId`, which Fineract keeps unique (ADR-0012). Each trial takes a fresh account from a pool created through the API when the target starts (ADR-0014). Fineract runs on PostgreSQL 16 or MariaDB 11.8, the latter with Fineract's own server settings, snapshot isolation off (ADR-0022). One or three Fineract replicas share the database behind HAProxy round robin, HAProxy included at one replica too (ADR-0017). The adapter talks to Fineract only over HTTP and reads its ledger only through the oracle's read-only role; it never writes to Fineract's database.

**The generic-rest adapter** drives a REST system described in YAML only (`--target generic-rest --config <name>.yaml`). It starts the Compose file the YAML names with the `docker compose` command, passing it the read-only oracle user to create, `PCK_ORACLE_USER` and `PCK_ORACLE_PASSWORD` with a password made for the run, and every `versions.lock` image as `PCK_IMAGE_<NAME>` (ADR-0026). One operation is the request the YAML's template describes, with the intent id, amount, currency and accounts filled in; an attempt without a key gets a fresh key, as on the reference target. The oracle runs the YAML's executions and balances queries, the balances with a `currency` column (ADR-0029), and the commit signal is the executions query narrowed to one intent (ADR-0027). An optional `replayedHeader` marks the target's replays as `200-replayed`. Instead of a Compose file, `start.url` attaches to a running environment pck never stops: it requires `--environment TEST` or `STAGING`, with no default, and the oracle connects with `PCK_ORACLE_USER` and `PCK_ORACLE_PASSWORD` from pck's own environment (ADR-0030). `targets/formance-ledger.yaml` describes Formance Ledger v2 this way.

**Cells** (ADR-0016): `pck controls` and `pck run` take the same cell flags, `--target`, `--db`, `--replicas`, `--endpoint` and `--config`, and name the cell from them: `<target>-<db>-r<replicas>`, where a YAML target given by `--config` is named after its file (ADR-0028), then `-<endpoint>` if given, then `-seeded-defect` under `--seeded-defect` (ADR-0024). The adapter is told the endpoint and `trials`, the operations the run will ask for. Timeout and retry policy are not flags: no cell can change them.

The runner finds an adapter by its `name()` through `ServiceLoader`; each adapter registers itself in `META-INF/services` (ADR-0009).

**Controls** (invariant 3): C0 passes only if every trial executed exactly once with zero drift; F1-S3 passes if at least one trial shows a duplicate, as the Fineract study's protocol pre-registers. Both run, each with the run's `--n` trials and their own result files, before any scenario; if either fails, the run is void (`pck` exits 3) and no scenario runs. A scenario then holds only if its event occurs in no trial (`pck` exits 4 otherwise). F1-S1 sends 50 concurrent attempts with one key per trial; its event is `executions > 1`. F1-S2 loses the first response after commit, then retries with the same key; its event is `executions > 1` or no definitive answer. F1-S5 sends an intent with a key, purges the target's processed keys through its own mechanism, then retries with the same key; its event is a second execution, and it runs only on a target with a key purge (Fineract). F1-S6 kills the target's process after its claim and before its outcome, inside the target's crash window, then retries with the same key; its event is a duplicate, a missed execution or no definitive answer, and it runs only on a target with a crash point (both do). F1-S7 sends the trial's intent with one key as the only request of two batches at once, each in one enclosing transaction, and retries neither; its event is any execution count other than one, its verdict lists the statuses the batches were answered with, and it runs only on a target with such a batch (Fineract). F1-S8 sends the first attempt while the target is made to fail it with an error it lists as recoverable, removes the cause, then retries with the same key; its event is any execution count other than one, a trial whose first attempt executed stops the run, and it runs only on a target that can fail an operation recoverably (Fineract). F1-S4 sends an intent with a key, then a second intent that reuses the key with twice the amount on the same accounts, both logged first; its event is a second execution under the key, and its verdict counts how the second requests were answered (4xx, 2xx, other). A trial whose commit is not observed stops the run, as it did not test the scenario.

## 6. Design rules

1. **Independent oracle.** Verdicts come from the ledger and the intent log only. The oracle uses its own read-only connection.
2. **Controls first.** C0 and F1-S3 run before any scenario. A failed control voids the run.
3. **Seeded-defect mode.** Each adapter can run F1-S2 with idempotency bypassed, to prove the oracle detects duplicates on that target: `pck run F1-S2 <cell flags> --seeded-defect`, whose cell id ends in `-seeded-defect`, so its results never mix with the cell's (ADR-0024).
4. **Reproducible.** Image digests pinned in `versions.lock`; seed = first 8 bytes, big-endian signed `long`, of SHA-256 over the UTF-8 string `"<scenario_id>|<cell_id>|<run_index>"`, stored in every result row; results are never edited by hand.
5. **Commit-triggered faults.** Faults fire on the system's commit event, never on a fixed delay.
6. **No core changes for a new target.** A new system needs one adapter class or one YAML file.
7. **Never production.** The kit refuses to run against a target that is not explicitly marked `TEST` or `STAGING`.
8. **One client.** Every attempt has a client timeout of 5 s. Retries stop at the first definitive answer (a 2xx, or a 4xx other than 408, 425 and 429) or after 5 attempts in all, backing off exponentially from 100 ms with full jitter drawn from the trial's seed.

## 7. Outputs

- Raw: `results/<scenario>/<cell>/<run>.csv` — `intent_id, attempts, statuses, executions, drift, time_to_answer_ms, seed`. `statuses` lists each attempt's outcome, `;`-separated: the HTTP status (`200-replayed` when the target marked the answer as served from its idempotency store, which the Fineract adapter reads from `x-served-from-cache`), `timeout` or `connection-failed`; a mark is the target's claim, never a verdict. `drift` is Σ over accounts of |actual − expected balance change|, the expected change being one execution of the intent: a duplicate or a missed transfer of 1.00 is a drift of 2.00. `time_to_answer_ms` runs from the first attempt until the first definitive answer arrived; it is empty if none arrived within 60 s.
- Summary: `results/summary.md` — one table per cell and run label (the files one `pck run` wrote together), per scenario: n, events, rate, 95% interval (Wilson, or rule-of-three upper bound for zero events, capped at 100%), statuses (each attempt's outcome as the result files write it, `200-replayed`, `timeout` and `connection-failed` included, counted over all attempts), verdict. `pck report` judges each file again with the same rules the run used, from the file alone. A passing control shows as Holds; a failed or missing control shows as Void, and so does every scenario of that run. Scenarios whose file has no trial are listed under the table, without a verdict. The file is derived, so rebuilding it replaces it; the result files are only read.
- Machine-readable: `results/summary.json`, for CI gates: the same runs and numbers as `summary.md`, written by the same `pck report`, with `schemaVersion` 1 (ADR-0031). Per run: `cell`, `run`, `scenarios` and `stopped`; per scenario: `id`, `n`, `events`, `rate` and `interval` (`method` `wilson` or `rule-of-three`, `lower`, `upper`) as proportions, `verdict` (`holds`, `refuted` or `void`), `evidence`, and `statuses`.

From v1.0, scenario IDs, the CLI, the result files, `summary.json` and the YAML target schema are the stable contract: changing one needs a major version (ADR-0031, pinned by `StableContractTest` and `StableYamlSchemaTest`). `summary.md` and the Java API are not part of it.

## 8. Out of scope (v1.x)

Load and performance testing · card-scheme protocols (ISO 8583) · general infrastructure chaos · a graphical UI · running against production.

## 9. Business model

The code is free. Revenue comes from services built on it:

1. **Free:** the kit, the published Fineract study, the scorecard. These build trust.
2. **Paid:** Readiness Assessment (two weeks, fixed scope). CodeAIForge writes the client adapter, runs the catalogue on staging, and delivers findings, a scorecard and a prioritised fix plan.
3. **Paid, optional:** fix implementation, and CI integration of the kit as a regression gate.

## 10. Milestones

| Milestone | Version | Content | Done when |
| --- | --- | --- | --- |
| M1 | `v0.1.0` | `pck-core`, `pck-oracle`, `pck-faults` (lost response), `pck-runner`, `reference` adapter, C0, F1-S1–S3 | Both controls pass against `java-payment-service` (done 2026-12-01, #9) |
| M2 | `v0.2.0` | `fineract` adapter, F1-S4–S8, crash faults, 3 replicas, MariaDB, seeded defect on Fineract (#14) | The Fineract study runs end to end with one command (done 2026-12-02, #24) |
| M3 | `v0.3.0` | `generic-rest` adapter, seeded-defect mode for the other adapters, `pck-report` polish | A third system tested with YAML only: Formance Ledger v2, in CI on every push (done 2026-12-03, #31) |
| M4 | `v1.0.0` | v1.0 release, documentation, repository made public with the Fineract study | Public tag and case-study page live |

Each milestone ends with its version's tag, created by the maintainer once the milestone's issues are closed and CI is green (CONTRIBUTING.md, Releases). The Fineract study pins the kit by tag: its `prereg-v1` follows `v0.2.0`.

**Scope rule until M2 is done:** no feature that the Fineract study does not use.

## 11. Success measures

- The Fineract study is reproduced by at least one outsider.
- Scenarios accepted, in whole or in part, into Apache Fineract® end-to-end tests.
- First paid Readiness Assessment delivered with the kit.
- An adapter for a new client system written in two days or less.

## 12. Open questions

- ~~Does `java-payment-service` already have Testcontainers tests that can serve as the M1 skeleton?~~ Resolved in [ADR-0001](adr/0001-reference-operation-is-payment-creation.md): it has in-process Testcontainers tests, which the kit cannot reuse; the adapter runs the service's image instead.
- How does each target expose a commit event (log line, database trigger, outbox row)? Reference target resolved in [ADR-0002](adr/0002-reference-commit-signal-reads-the-committed-row.md): the committed `payment` row, read on the oracle's connection. Apache Fineract® resolved in [ADR-0015](adr/0015-fineract-claim-and-commit-signals.md): the ledger row for the commit, and the command row at `UNDER_PROCESSING` for the claim F1-S6 needs.
- ~~Which HTTP client drives Apache Fineract®?~~ Resolved in the study (`PROTOCOL.md` §3, its issue #1): the kit's own JDK client, one request per attempt, so every status, timeout or failed connection is recorded as the server produced it.
- ~~Should F1-S5 run by default?~~ Resolved in [ADR-0020](adr/0020-f1-s5-runs-only-where-the-target-purges-its-own-keys.md): it runs only on a target whose adapter can trigger the target's own purge (Fineract's job, its threshold at 0 days); elsewhere it is refused before the controls, never reported as holding.
- Trademark search for "Payment Correctness Kit" in classes 9 and 42 before using the name in paid material.
- ~~The `generic-rest` YAML example in `README.md` has a balances query without a `currency` column, which the JDBC oracle requires. Add the column to the example, or let the YAML declare one currency for the target?~~ Resolved in [ADR-0029](adr/0029-a-yaml-target-names-one-currency-and-its-balances-query-returns-it.md): both, each where it belongs: `operation.currency` for the operations, and a `currency` column in the balances query, as the oracle requires.
- ~~Every M1 target is started by its adapter as local containers, so the runner marks it `TEST`. Attaching to an existing environment by URL (M3) must take the environment from a required `--environment` flag, never a default (invariant 7). Decide the flag with the `generic-rest` adapter.~~ Resolved in [ADR-0030](adr/0030-an-attached-target-takes-its-environment-from-a-required-flag.md): `--environment TEST|STAGING`, required for a target given by `start.url`, refused for one pck starts itself; `PRODUCTION` is a usage error.
- ~~Does MariaDB Connector/J refuse writes inside the oracle's read-only transaction (`setReadOnly(true)`, auto-commit off), as PostgreSQL does?~~ Yes: resolved in [ADR-0022](adr/0022-fineract-runs-on-mariadb-as-its-own-setup-configures-it.md). A write hidden in a function called from a `SELECT` is refused with "Cannot execute statement in a READ ONLY transaction", even as `root` (`MariaDbReadOnlyIT`); MariaDB has no DML in a CTE.
