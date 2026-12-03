# Payment Correctness Kit

**Prove your payments stay correct when things fail.**

Payment Correctness Kit (`pck`) is a fault-injection test kit for payment APIs. It drives a payment system through lost responses, concurrent retries and process crashes, then checks the system's own ledger to prove that every business operation was executed exactly once: no double charges, no lost operations.

[![License: Apache 2.0](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)
![Status: pre-alpha](https://img.shields.io/badge/status-pre--alpha-orange.svg)
![Java 21](https://img.shields.io/badge/Java-21-informational.svg)

> **Status: pre-alpha.** APIs, scenario IDs and report formats may change until v1.0. See the [Roadmap](#roadmap).

---

## Why

Clients retry payment calls when they time out. If the server already committed the first attempt, a retry that is not handled correctly posts the operation twice. Most teams *believe* their retries are safe because they send idempotency keys, but few test what actually happens when:

- a response is lost **after** the server committed,
- two replicas receive the same key at the same moment,
- the process dies between accepting a request and recording its outcome,
- a key is reused with a different payload, or after the server forgot it.

Happy-path integration tests never reach these states. The first real test is usually a production incident followed by manual reconciliation.

## How it works

```mermaid
flowchart LR
    runner["Scenario runner"] -- attempts --> proxy["Fault proxy<br/>(Toxiproxy)"]
    proxy -- HTTP --> sut["System under test<br/>(1..N replicas)"]
    sut -- responses --> proxy
    proxy -- responses --> runner
    runner -- "intent log" --> oracle["Oracle: compares the client intent log<br/>with the ledger (read-only SQL)<br/>duplicates · missed executions · ledger drift ·<br/>time to definitive answer"]
    sut -- ledger --> oracle

    classDef kit fill:#1f4e79,color:#fff,stroke:#1f4e79
    classDef fault fill:#ef6c00,color:#fff,stroke:#ef6c00
    classDef target fill:#757575,color:#fff,stroke:#757575
    classDef ledger fill:#2e7d32,color:#fff,stroke:#2e7d32
    class runner kit
    class proxy fault
    class sut target
    class oracle ledger
```

1. **Intent first.** Before the first attempt, the runner records each business operation in an intent log with its own `intent_id`.
2. **Inject the fault.** The fault is triggered by the system's commit event, not by wall-clock timing, so a "lost response after commit" is exactly that.
3. **Judge from the ledger, not the API.** After each trial, the oracle queries the system's database on a separate read-only connection and compares it with the intent log. API responses are recorded but never trusted as the verdict.
4. **Controls first.** A positive control (a scenario that *must* produce duplicates) and a negative control (no fault, so no duplicates) run before anything else. If either fails, the run is void.

[How the kit works](docs/architecture/overview.md) shows the modules, a run and a trial end to end, each fault, and the targets at run time.

## Scenario catalogue

Family **F1: Retries and idempotency** (v1.0):

| ID | Scenario | Question |
| --- | --- | --- |
| F1-S1 | Same key, N concurrent attempts | Does exactly one attempt win? |
| F1-S2 | Same key, response lost after commit, retry | Is the stored result replayed, not re-executed? |
| F1-S3 | No key, response lost after commit, retry | Positive control: duplicates are expected |
| F1-S4 | Same key, different payload | Is the second request rejected rather than silently replayed? |
| F1-S5 | Same key after the key store expired or purged it | Does a late retry execute again? |
| F1-S6 | Process killed between claim and outcome | Does the client ever get a definitive answer? |
| F1-S7 | Same key in concurrent batches | Does exactly one batch commit? |
| F1-S8 | Recoverable error, then retry | Is the key released and the retry executed exactly once? |
| C0 | No fault | Negative control: zero duplicates, zero drift |

Further families are on the [Roadmap](#roadmap).

## Quick start

> Implemented: the `reference` target, and the `fineract` target on PostgreSQL or MariaDB with one or three replicas; the controls and F1-S1 to F1-S8 (F1-S5, F1-S7 and F1-S8 on Fineract only); `generic-rest`, any REST system from a YAML file and its Compose file, started from its Compose file or attached to by URL; and the seeded defect on every target (on Fineract, the study's build with the idempotency check removed; elsewhere, a fresh key on every attempt). Every Fineract cell runs them all in the `Fineract end to end` workflow.

Requirements: Java 21, Docker (for Testcontainers).

```bash
# Build the pck command once
./gradlew :pck-runner:installDist
alias pck="$PWD/pck-runner/build/install/pck/bin/pck"

# Run the negative and positive controls against the bundled reference system, 10 trials each
pck controls --target reference --n 10

# Run F1-S2 100 times against the reference system; the controls run first
pck run F1-S2 --target reference --n 100

# Build summary.md and summary.json from the raw results
pck report results/
```

A cell is named by its flags (ADR-0016): `--target`, `--db`, `--replicas`, and for Apache Fineract® `--endpoint` (`repayment`, `deposit` or `transfer`). For example, this runs the controls, then F1-S2, 3,000 trials each, on the cell `fineract-postgres-r1-repayment`:

```bash
pck run F1-S2 --target fineract --endpoint repayment --n 3000

# The same cell on MariaDB, three replicas: fineract-mariadb-r3-repayment
pck run F1-S2 --target fineract --db mariadb --replicas 3 --endpoint repayment --n 3000

# The seeded defect: Fineract with its idempotency check removed; results go to fineract-postgres-r1-repayment-seeded-defect
pck run F1-S2 --target fineract --endpoint repayment --seeded-defect --n 100
```

`pck controls` prints one line per control and exits 0 if both pass, or 3 if either fails: the run is then void, and `pck run` runs no scenario after a failed control. After passing controls, `pck run` prints the scenario's verdict and exits 0 if it holds, or 4 if it is refuted (the scenario's event occurred in at least one trial). Usage errors exit 1; features not implemented yet exit 2. Results go to `--results` (default `results/`). `pck report <dir>` judges every result file again from the file alone and writes `<dir>/summary.md`, one table per cell and run, and `<dir>/summary.json` with the same numbers for CI gates; it only reads the result files.

Each run writes one CSV row per trial (`intent_id, attempts, statuses, executions, drift, time_to_answer_ms, seed`); a status the target marked as served from its idempotency store reads `200-replayed`. `pck report` turns them into a `summary.md` with, per scenario: event rate, 95% interval (Wilson, or rule-of-three for zero events), how often each status occurred over all attempts (`201 ×3, timeout ×3`), and verdict.

## Testing your own system

The kit talks to a system only through a **target adapter**. An adapter provides four things:

1. **Start:** a Compose file or the URL of an existing environment.
2. **Operation:** a valid business operation for the system: accounts it knows, an amount it accepts.
3. **Send:** how to submit one business operation, with or without an idempotency key.
4. **Oracle query:** read-only SQL that returns executions per `intent_id` and account balances.

Simple REST systems need no code, only a YAML file and a Compose file that starts the system:

```yaml
# targets/my-psp.yaml (illustrative): the cell is my-psp-postgres-r1
start:
  compose: my-psp.compose.yml        # relative to this file; must create the read-only user pck passes it
  service: api                       # the service attempts go to, and its port
  port: 8080
operation:
  method: POST
  path: /v1/payments
  idempotencyHeader: Idempotency-Key
  replayedHeader: Idempotent-Replayed  # optional: set to true on an answer served from the key store
  account: ACC-1
  counterparty: ACC-2                  # optional: without one, the operation is a deposit to account
  amount: "1.00"
  currency: EUR
  body: '{"from": "{{account}}", "to": "{{counterparty}}", "amount": {{amount}}, "currency": "{{currency}}", "reference": "{{intent_id}}"}'
oracle:
  service: db
  port: 5432
  datasource: jdbc:postgresql://{{host}}:{{port}}/psp
  executions: >
    SELECT reference AS intent_id, count(*) AS executions
    FROM payments WHERE status <> 'REVERSED' GROUP BY reference
  balances: SELECT account_id, balance, currency FROM accounts
```

```bash
pck run F1-S2 --target generic-rest --config targets/my-psp.yaml --n 100
```

The cell is named after the file: `my-psp-postgres-r1`. `pck` starts the Compose file with `docker compose`, which must be installed. It passes the file `PCK_ORACLE_USER` and `PCK_ORACLE_PASSWORD`, a database user the file must create with read access only and a password made for the run, and `PCK_IMAGE_<NAME>` for every image in `versions.lock`. Each published port is read from Compose. An attempt without a key gets a fresh key, so a system that requires one still sees every retry as new. [`targets/formance-ledger.yaml`](targets/formance-ledger.yaml) describes Formance Ledger v2 this way.

To test an environment that is already running, such as staging, give `start: {url: https://staging.example:443}` instead of a Compose file, and the database's own JDBC URL as `oracle.datasource`. pck then needs `--environment TEST` or `--environment STAGING`, with no default, and refuses `PRODUCTION`. It reads the oracle's credentials from `PCK_ORACLE_USER` and `PCK_ORACLE_PASSWORD` in its environment, which must be a database user that may only read; it never stops an environment it did not start.

Adapters shipped with v1.0: `reference`, `fineract`, `generic-rest`.

Example targets in [`targets/`](targets/), described in YAML only and run by CI on every push:

| Target | System | Cell |
| --- | --- | --- |
| [`formance-ledger.yaml`](targets/formance-ledger.yaml) | Formance Ledger v2 (v2.4.18) on PostgreSQL 16 | `formance-ledger-postgres-r1` |

## Results you can trust

- **Reproducible:** container images are pinned by digest, and every result row carries its random seed.
- **Self-checking:** controls plus a seeded-defect mode (idempotency deliberately broken) prove the oracle detects what it claims to detect.
- **Independent verdict:** the oracle never uses the system's API to decide whether an operation executed.

## Roadmap

| Family | Question | Target |
| --- | --- | --- |
| F1 Retries and idempotency | Does a retried operation execute exactly once? | v1.0 |
| F2 Concurrent balance updates | Can parallel debits overdraw or lose an update? | v1.1 |
| F3 Events and outbox | Is every committed operation published exactly once? | v1.2 |
| F4 Unknown outcomes downstream | When a PSP or scheme times out, does the system reach a definite, reconcilable state? | v1.3 |

Out of scope: load and performance testing, card-scheme protocols (ISO 8583), general-purpose chaos engineering.

## Case studies

- **Apache Fineract®: exactly-once execution of money-moving APIs.** Pre-registered study in [`codeaiforge/idempotency-study-fineract`](https://github.com/codeaiforge/idempotency-study-fineract). Results will be published at v1.0.

## Professional services

The kit is free. CodeAIForge offers a fixed-scope, two-week **Readiness Assessment**: we write the adapter for your system, run the catalogue against your staging environment, and deliver findings, a scorecard and a prioritised fix plan. Contact: [codeaiforge.com](https://www.codeaiforge.com/).

## Contributing

Contributions are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) first: every commit must be signed off under the [Developer Certificate of Origin](https://developercertificate.org/).

## Security

Do not open public issues for vulnerabilities. See [SECURITY.md](SECURITY.md).

## Licence and trademarks

Licensed under the [Apache License, Version 2.0](LICENSE). See [NOTICE](NOTICE).

"CodeAIForge" and "Payment Correctness Kit" are names of CodeAIForge; the licence does not grant rights to use them.

Apache®, Apache Fineract® and Fineract® are trademarks of the Apache Software Foundation. This project is independent and is not affiliated with or endorsed by the Apache Software Foundation.
