# How the kit works

This page explains how the parts of Payment Correctness Kit fit together: which module depends on which, what one `pck run` does, how a trial reaches its verdict, how faults are injected, and what each target looks like at run time. It is the place to start. The detailed decisions are the ADRs in [`docs/adr/`](../adr/), and this page links to them; where they and this page differ, they are right and this page needs fixing. Scope and milestones are in [`docs/PRODUCT.md`](../PRODUCT.md).

**Status:** every diagram shows what is **implemented** on `main` unless a part is labelled **planned**. Each one is drawn from the classes it names (`PckCommand`, `ControlGate`, `Trial`, `FineractTarget`, …), so a change to those classes updates the diagram in the same change.

Reading order for a new contributor: this page, then [`docs/PRODUCT.md`](../PRODUCT.md) §5 (the target adapter contract), then the ADRs it cites.

## Contents

1. [Modules](#1-modules)
2. [A run, end to end](#2-a-run-end-to-end)
3. [One trial](#3-one-trial)
4. [A response lost after commit](#4-a-response-lost-after-commit)
5. [A process killed between claim and outcome](#5-a-process-killed-between-claim-and-outcome)
6. [The targets at run time](#6-the-targets-at-run-time)
7. [What the verdict trusts](#7-what-the-verdict-trusts)

Colours are the same in every diagram:

| Colour | Means |
| --- | --- |
| Blue | The kit's core: knows no target (invariant 6) |
| Green | Reads the ledger, read-only: the only source of verdicts (invariant 1) |
| Orange | Injects faults |
| Grey | The system under test and what it runs on |
| Dashed arrow | A runtime-only dependency, or a fault's effect |

## 1. Modules

Each module depends only on what its arrow shows; `pck-architecture-tests` enforces it with ArchUnit (`CLAUDE.md`, module boundaries). The runner reaches the adapters only at runtime, through `ServiceLoader` ([ADR-0009](../adr/0009-the-runner-finds-adapters-by-name-through-serviceloader.md)).

```mermaid
flowchart TB
    runner["pck-runner<br/>CLI, ControlGate, TrialLoop,<br/>ResultWriter, ResultReader, Report"]
    scenarios["pck-scenarios<br/>controls, F1 scenarios, Trial, Rule"]
    report["pck-report<br/>SummaryMarkdown, SummaryJson"]
    faults["pck-faults<br/>FaultProxy, ToxiproxyFaultInjector"]
    oracle["pck-oracle<br/>JdbcLedgerOracle, JdbcCommitSignal"]
    core["pck-core<br/>model, TargetAdapter contract,<br/>IntentLog, AttemptGate, Seeds, stats"]
    ref["pck-adapter-reference"]
    fin["pck-adapter-fineract"]
    gen["pck-adapter-generic-rest<br/>GenericRestAdapter, ComposeTarget"]

    runner --> scenarios
    runner --> report
    runner --> faults
    runner --> oracle
    scenarios --> faults
    scenarios --> core
    faults --> core
    oracle --> core
    report --> core
    ref --> core
    ref --> oracle
    fin --> core
    fin --> oracle
    gen --> core
    gen --> oracle
    runner -.->|"runtime only, ServiceLoader"| ref
    runner -.->|"runtime only, ServiceLoader"| fin
    runner -.->|"runtime only, ServiceLoader"| gen

    classDef kit fill:#1f4e79,color:#fff,stroke:#1f4e79
    classDef ledger fill:#2e7d32,color:#fff,stroke:#2e7d32
    classDef fault fill:#ef6c00,color:#fff,stroke:#ef6c00
    classDef target fill:#757575,color:#fff,stroke:#757575
    class runner,scenarios,report,core kit
    class oracle ledger
    class faults fault
    class ref,fin,gen target
```

## 2. A run, end to end

`pck run <scenario> --target <name> [--db …] [--replicas …] [--endpoint …] [--seeded-defect] --n <n>` ([ADR-0016](../adr/0016-a-cell-is-named-by-pck-flags.md), [ADR-0024](../adr/0024-seeded-defect-is-a-cli-flag-with-its-own-cell.md)). The controls always run first, on the same cell, with the same `n` (invariant 3). `pck controls` is the same flow without the scenario.

```mermaid
sequenceDiagram
    autonumber
    actor User
    participant CLI as PckCommand
    participant Adapter as TargetAdapter
    participant Target as System under test
    participant Proxy as FaultProxy (Toxiproxy)
    participant Gate as ControlGate
    participant TL as TrialLoop
    participant CSV as ResultWriter

    User->>CLI: pck run F1-S2 --target fineract --endpoint deposit --n 3000
    CLI->>CLI: check flags, derive the cell id
    CLI->>Adapter: find by name (ServiceLoader)
    opt --seeded-defect
        CLI->>Adapter: idempotencyBypass().enable(), before the start
    end
    CLI->>Adapter: start(TargetConfig: TEST, trials, db, replicas, endpoint)
    Adapter->>Adapter: EnvironmentGuard: TEST or STAGING only (invariant 7)
    Adapter->>Target: start containers from versions.lock
    Adapter-->>CLI: TargetHandle (base URI)
    CLI->>Proxy: start in front of the base URI (ADR-0008)
    CLI->>CLI: scenario unsupported on this target? usage error, exit 1
    CLI->>Gate: run C0, then F1-S3
    loop each control: n trials
        Gate->>TL: run(control)
        TL->>CSV: one row per trial
    end
    alt a control failed
        Gate-->>CLI: Verdict.Void
        CLI-->>User: VOID, exit 3, no scenario runs
    else both passed
        CLI->>TL: run(scenario), n trials
        TL->>CSV: one row per trial
        CLI->>CLI: judge with the scenario's Rule
        CLI-->>User: holds (exit 0) or REFUTED (exit 4)
    end
    CLI->>Target: stop everything it started
```

Every result file is `results/<scenario>/<cell>/<run>.csv`, created once and left read-only (invariant 5). `pck report <dir>` reads them back and judges each again with the same `Rule`, so a run and its report cannot disagree:

```mermaid
flowchart LR
    csv["results/&lt;scenario&gt;/&lt;cell&gt;/&lt;run&gt;.csv<br/>read-only"] --> reader["ResultReader"]
    reader --> rule["Rule<br/>same as the run's"]
    rule --> summary["summary.md, summary.json<br/>one table per cell and run;<br/>failed control: Void"]
    classDef kit fill:#1f4e79,color:#fff,stroke:#1f4e79
    class reader,rule,summary kit
```

## 3. One trial

What every scenario does in `Trial`. The intent is logged before anything is sent (invariant 2), attempts go only through `AttemptGate`, and executions and drift come only from the ledger (invariant 1). The seed is derived from the scenario, cell and trial index, and is the only randomness (invariant 5).

```mermaid
sequenceDiagram
    autonumber
    participant TL as TrialLoop
    participant Trial
    participant Adapter as TargetAdapter
    participant Log as IntentLog
    participant Gate as AttemptGate
    participant Target as System under test
    participant Oracle as LedgerOracle (read-only)

    TL->>Trial: begin(seed = Seeds.derive(scenario, cell, i))
    Trial->>Adapter: operation(target, intentId from the seed)
    Adapter-->>Trial: accounts, amount (Fineract: a fresh account, ADR-0014)
    Trial->>Oracle: balances() before
    Trial->>Log: record(intent)
    loop attempts, retried until a definitive answer or 5 attempts
        Trial->>Gate: permit(intentId, n)
        Gate->>Log: logged? if not, refuse before sending
        Gate->>Adapter: send(operation, key policy, 5 s timeout)
        Adapter->>Target: HTTP request, the intent id in the body
        Target-->>Adapter: status, timeout or failed connection
        Adapter-->>Trial: AttemptOutcome (body discarded, a batch's read for its status only)
    end
    Trial->>Oracle: executions(intentId), balances() after
    Trial-->>TL: TrialResult: attempts, executions, drift, time to answer, seed
```

The retry policy, the 5 s client timeout and the 60 s limit for a definitive answer are fixed in the kit, as the Fineract study pre-registers them; no flag changes them (`docs/PRODUCT.md` §6, rule 8).

## 4. A response lost after commit

F1-S2 (same key) and the positive control F1-S3 (no key). Toxiproxy drops every response while the fault is armed; the retry waits for the target's commit, read from the ledger, never for a delay (invariant 4, [ADR-0002](../adr/0002-reference-commit-signal-reads-the-committed-row.md), [ADR-0015](../adr/0015-fineract-claim-and-commit-signals.md)).

```mermaid
sequenceDiagram
    autonumber
    participant Trial
    participant Faults as ToxiproxyFaultInjector
    participant Proxy as Toxiproxy
    participant Target as System under test
    participant Signal as CommitSignal (read-only)

    Trial->>Faults: arm(LostResponseAfterCommit)
    Faults->>Proxy: timeout toxic of 0, downstream
    Trial->>Proxy: attempt 1
    Proxy->>Target: request
    Target->>Target: commit
    Target-->>Proxy: response
    Proxy--xTrial: dropped, the client times out
    Trial->>Faults: awaitTriggered()
    Faults->>Signal: awaitCommit(intentId)
    Signal-->>Faults: the ledger row is there
    Trial->>Faults: disarm()
    Trial->>Proxy: retry, same key (F1-S2) or none (F1-S3)
    Proxy->>Target: request
    Target-->>Trial: replay (F1-S2) or a second execution (F1-S3)
```

## 5. A process killed between claim and outcome

F1-S6 ([ADR-0018](../adr/0018-a-crash-point-kills-the-claimant-inside-a-held-window.md)). On Apache Fineract® the claim commits before the business transaction, which then needs only milliseconds, so the crash point holds a window open: a row lock on the trial's account, on an admin connection the adapter owns. The kill still fires on the claim signal, never on a delay. With several replicas, only the one that claimed is killed.

```mermaid
sequenceDiagram
    autonumber
    participant Trial
    participant Crash as FineractCrashPoint
    participant DB as PostgreSQL
    participant HA as HAProxy
    participant R as Fineract replica k

    Trial->>Crash: hold(operation)
    Crash->>DB: SELECT … FOR UPDATE the account row (admin connection)
    Trial->>HA: attempt 1, on its own thread
    HA->>R: request
    R->>DB: commit the command row, status 4 (the claim)
    R->>DB: business transaction blocks on the account row
    Crash->>DB: claim seen (read-only connection)
    Crash->>DB: which session waits on the lock? its address names replica k
    Crash->>R: SIGKILL
    R--xTrial: connection fails
    Crash->>R: start the same container
    HA->>R: health check: up again
    Trial->>Crash: close: release the lock
    DB->>DB: the dead session never commits: rolled back
    Trial->>HA: retries, same key, until a definitive answer or 5 attempts
```

The reference target's crash point ([ADR-0019](../adr/0019-reference-crash-point-locks-the-payment-table-behind-haproxy.md)) follows the same steps with another window: its claim and payment commit in one transaction, so it holds `LOCK TABLE payment IN SHARE MODE`, and the claimant is the session blocked by it that has inserted into `idempotency_key`.

## 6. The targets at run time

The fault proxy sits in front of whatever base URI a target exposes. Oracles connect as a role that may only read (`pck_oracle`).

### Reference: `codeaiforge/java-payment-service`

```mermaid
flowchart LR
    pck["pck"] --> proxy["Toxiproxy"]
    proxy --> ha["HAProxy"]
    ha --> svc["java-payment-service<br/>POST /payments"]
    svc --> pg[("PostgreSQL 18<br/>payment, idempotency_key")]
    svc --> kafka["Kafka + Apicurio"]
    svc --> wm["WireMock<br/>account, limit, payment systems"]
    oracle["oracle and commit signal<br/>role pck_oracle, SELECT only"] --> pg
    crash["crash point<br/>admin connection: table lock only"] -.-> pg

    classDef ledger fill:#2e7d32,color:#fff,stroke:#2e7d32
    classDef fault fill:#ef6c00,color:#fff,stroke:#ef6c00
    classDef target fill:#757575,color:#fff,stroke:#757575
    classDef kit fill:#1f4e79,color:#fff,stroke:#1f4e79
    class pck kit
    class proxy,crash fault
    class ha,svc,pg,kafka,wm target
    class oracle ledger
```

Decisions: [ADR-0001](../adr/0001-reference-operation-is-payment-creation.md) to [ADR-0007](../adr/0007-adapters-use-pck-oracle-for-read-only-jdbc.md), and [ADR-0019](../adr/0019-reference-crash-point-locks-the-payment-table-behind-haproxy.md) for HAProxy and the crash point.

### Apache Fineract®

One cell runs one endpoint (repayment, deposit or transfer). Every request carries the intent id as its payment detail's `receiptNumber`. One or three replicas share the database behind HAProxy, which fronts the target at every replica level.

```mermaid
flowchart LR
    pck["pck"] --> proxy["Toxiproxy"]
    proxy --> ha["HAProxy<br/>round robin"]
    ha --> r1["Fineract 1"]
    ha --> r2["Fineract 2"]
    ha --> r3["Fineract 3"]
    r1 --> pg[("PostgreSQL 16 or MariaDB 11.8<br/>fineract_default")]
    r2 --> pg
    r3 --> pg
    oracle["oracle, commit and claim signals<br/>role pck_oracle, SELECT only"] --> pg
    crash["crash point<br/>admin connection: row lock only"] -.-> pg

    classDef ledger fill:#2e7d32,color:#fff,stroke:#2e7d32
    classDef fault fill:#ef6c00,color:#fff,stroke:#ef6c00
    classDef target fill:#757575,color:#fff,stroke:#757575
    classDef kit fill:#1f4e79,color:#fff,stroke:#1f4e79
    class pck kit
    class proxy,crash fault
    class ha,r1,r2,r3,pg target
    class oracle ledger
```

Decisions: [ADR-0011](../adr/0011-fineract-images-are-built-in-the-study-repository.md) to [ADR-0018](../adr/0018-a-crash-point-kills-the-claimant-inside-a-held-window.md), and [ADR-0022](../adr/0022-fineract-runs-on-mariadb-as-its-own-setup-configures-it.md) for MariaDB. The Fineract images in `versions.lock` are the study's own builds of its pinned commit: `fineract`, and `fineract-seeded-defect` with the idempotency check removed (#14).

### Any REST system, from YAML: Formance Ledger v2

`generic-rest` starts the target's own Compose file with `docker compose`, sends the request its YAML describes, and reads the ledger with the YAML's queries as the read-only user the Compose file creates from `PCK_ORACLE_USER` and `PCK_ORACLE_PASSWORD`. The commit signal is the executions query narrowed to one intent. With `start.url` instead, it attaches to a running environment it never stops, which `--environment TEST` or `STAGING` must name ([ADR-0030](../adr/0030-an-attached-target-takes-its-environment-from-a-required-flag.md)), and the oracle connects with `PCK_ORACLE_USER` and `PCK_ORACLE_PASSWORD` from pck's environment. `targets/formance-ledger.yaml` describes Formance Ledger v2 this way: every operation moves 1.00 EUR from `world` to `pck:dest`, with the intent id in the transaction's metadata.

```mermaid
flowchart LR
    pck["pck"] --> proxy["Toxiproxy"]
    proxy --> ledger["Formance Ledger v2<br/>POST /v2/pck/transactions"]
    ledger --> pg[("PostgreSQL 16<br/>_default.transactions,<br/>accounts_volumes")]
    compose["docker compose<br/>formance-ledger.compose.yml"] -.->|"starts, removes"| ledger
    compose -.-> pg
    oracle["oracle and commit signal<br/>user pck_oracle, SELECT only"] --> pg

    classDef ledger fill:#2e7d32,color:#fff,stroke:#2e7d32
    classDef fault fill:#ef6c00,color:#fff,stroke:#ef6c00
    classDef target fill:#757575,color:#fff,stroke:#757575
    classDef kit fill:#1f4e79,color:#fff,stroke:#1f4e79
    class pck,compose kit
    class proxy fault
    class ledger,pg target
    class oracle ledger
```

Decisions: [ADR-0026](../adr/0026-generic-rest-targets-start-with-the-docker-compose-command.md) to [ADR-0030](../adr/0030-an-attached-target-takes-its-environment-from-a-required-flag.md).

## 7. What the verdict trusts

```mermaid
flowchart LR
    subgraph trusted["Decides the verdict"]
        log["Intent log<br/>written before the first attempt"]
        ledger["Ledger rows<br/>read-only role"]
        rule["Rule<br/>per scenario"]
    end
    subgraph recorded["Recorded, never trusted"]
        status["HTTP statuses, timeouts"]
        bodies["Response bodies: discarded"]
    end
    log --> rule
    ledger --> rule
    rule --> verdict["Holds / Refuted / Void"]
    status -.->|"evidence only"| verdict

    classDef ledger fill:#2e7d32,color:#fff,stroke:#2e7d32
    classDef kit fill:#1f4e79,color:#fff,stroke:#1f4e79
    classDef target fill:#757575,color:#fff,stroke:#757575
    class log,ledger ledger
    class rule,verdict kit
    class status,bodies target
```

- A verdict comes from the ledger and the intent log alone (invariant 1). Statuses explain a verdict; they never make it.
- A failed control voids the run: the kit cannot then tell the target's defects from its own blind spots (invariant 3).
- The kit refuses any target not marked `TEST` or `STAGING` (invariant 7).

## Keeping this document accurate

When a change touches a class a diagram names, update the diagram in the same change. A new ADR that changes a flow on this page links from the section it changes.
