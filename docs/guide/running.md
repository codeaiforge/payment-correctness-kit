# Running pck and reading its results

This guide is for anyone running the kit against a target for the first time. It covers every `pck` command and flag, what each exit code means, and how to read the result files and both summaries. To describe your own system, see [the YAML target reference](yaml-targets.md); to write an adapter in code, see [writing a code adapter](adapters.md).

## Install

You need Java 21 and Docker. A YAML target started from a Compose file also needs Docker Compose v2.

From v1.0.0, every [release](https://github.com/codeaiforge/payment-correctness-kit/releases) carries `pck-<version>.zip` and its SHA-256, so you can run `pck` without building it:

```bash
v=1.0.0
curl -fLO https://github.com/codeaiforge/payment-correctness-kit/releases/download/v$v/pck-$v.zip
curl -fLO https://github.com/codeaiforge/payment-correctness-kit/releases/download/v$v/pck-$v.zip.sha256
sha256sum -c pck-$v.zip.sha256 && unzip -q pck-$v.zip
alias pck="$PWD/pck-$v/bin/pck"
```

Or build it from source:

```bash
./gradlew :pck-runner:installDist
alias pck="$PWD/pck-runner/build/install/pck/bin/pck"
pck --version
```

## Commands

| Command | What it does |
| --- | --- |
| `pck list` | Prints the scenario catalogue: ID, family, whether it is a control, and title. |
| `pck controls <cell flags> [--n N] [--results DIR]` | Starts the target and runs both controls, C0 and F1-S3, `N` trials each. |
| `pck run <scenario-id> <cell flags> [--n N] [--results DIR]` | Starts the target, runs both controls, and then, only if both passed, runs the scenario, `N` trials each. |
| `pck report <dir>` | Judges every result file under `<dir>` again and writes `<dir>/summary.md` and `<dir>/summary.json`. |
| `pck --help`, `pck --version` | Prints the command list, or the version. Every command also takes `--help`, for example `pck run --help`. |

`pck controls` and `pck run` start the target themselves, put a fault proxy in front of it, and stop everything they started when they finish. A target given by URL is attached to and never stopped.

### Cell flags

A cell is one configuration of one target, and its id names the directory its results go to ([ADR-0016](../adr/0016-a-cell-is-named-by-pck-flags.md)).

| Flag | Values | Default | Meaning |
| --- | --- | --- | --- |
| `--target` | `reference`, `fineract`, `generic-rest` | required | The adapter. |
| `--config` | `<name>.yaml`, lower-case letters, digits and hyphens | none | The YAML file of a `generic-rest` target. The cell is named after the file, not the adapter ([ADR-0028](../adr/0028-a-yaml-targets-cell-is-named-after-its-file.md)). Other targets refuse it. |
| `--db` | `postgres`, `mariadb` | `postgres` | The target's database. `reference` runs on PostgreSQL only; a YAML target must match its `oracle.datasource`. |
| `--replicas` | `>= 1` | `1` | Target replicas behind a load balancer. `fineract` only. |
| `--endpoint` | `fineract`: `repayment`, `deposit`, `transfer` | none | The operation every trial sends, for a target with several. Required for `fineract`, refused by the others. |
| `--seeded-defect` | | off | Runs the target with its idempotency deliberately broken, to prove the oracle detects duplicates on it. The cell id ends in `-seeded-defect`, so these results never mix with the real ones ([ADR-0024](../adr/0024-seeded-defect-is-a-cli-flag-with-its-own-cell.md)). |
| `--environment` | `TEST`, `STAGING` | none | Where a target attached to by URL runs. Required for such a target, refused for one pck starts itself, and `PRODUCTION` is always refused ([ADR-0030](../adr/0030-an-attached-target-takes-its-environment-from-a-required-flag.md)). |

The cell id is `<target>-<db>-r<replicas>`, then `-<endpoint>` if given, then `-seeded-defect`. For example, `--target fineract --db mariadb --replicas 3 --endpoint deposit` is `fineract-mariadb-r3-deposit`, and `--target generic-rest --config targets/formance-ledger.yaml` is `formance-ledger-postgres-r1`.

### Run flags

| Flag | Default | Meaning |
| --- | --- | --- |
| `--n` | `1` | Trials of each control and of the scenario, `>= 1`. |
| `--results` | `results` | The results directory. |

The client is fixed, so no cell can change it: a 5 s timeout per attempt, and retries that stop at the first definitive answer (a 2xx, or a 4xx other than 408, 425 and 429) or after 5 attempts in all, backing off exponentially from 100 ms with jitter drawn from the trial's seed.

## Exit codes

| Code | Meaning | What to do |
| --- | --- | --- |
| 0 | Both controls passed and, for `pck run`, the scenario holds: its event occurred in no trial. | Nothing; read the summary. |
| 1 | Usage error: an unknown flag, scenario or target, or a flag the target refuses. Nothing was started. | Fix the command; the message names the problem. |
| 2 | The scenario is catalogued but not implemented yet. | Kept as a guard; every F1 scenario is implemented. |
| 3 | A control failed: the run is void, and no scenario ran after it. | Read the control's line. A failed C0 means the target duplicates or loses operations without any fault, or the oracle's queries are wrong; a failed F1-S3 means the oracle could not see a duplicate it should have. |
| 4 | Both controls passed and the scenario is refuted: its event occurred in at least one trial. | Read the verdict's first exception, then the result file. |

A scenario the target cannot run, such as F1-S5 on a target without a key purge, is refused before the controls with exit 1.

## The scenarios

`pck list` prints the catalogue. Each scenario has an event; it holds only if the event occurs in no trial.

| ID | What a trial does | Event |
| --- | --- | --- |
| C0 | No fault, same key, one attempt. | Not exactly one execution, or any drift. The control passes only if every trial executed exactly once with zero drift. |
| F1-S3 | No key, the response is lost after the commit, then a retry. | The control passes if at least one trial shows a duplicate. |
| F1-S1 | 50 concurrent attempts with one key. | More than one execution. |
| F1-S2 | One key, the first response is lost after the commit, then retries. | More than one execution, or no definitive answer. |
| F1-S4 | One key, then a second intent that reuses it with twice the amount. | A second execution under the key. The verdict counts how the second requests were answered. |
| F1-S5 | One key, the target purges its processed keys, then a retry. | A second execution. Needs a key purge: `fineract`. |
| F1-S6 | The process is killed between its claim and its outcome, then retries. | A duplicate, a missed execution, or no definitive answer within 60 s. Needs a crash point: `reference`, `fineract`. |
| F1-S7 | One key as the only request of two batches sent at once. | Any execution count other than one. Needs a batch endpoint: `fineract`. |
| F1-S8 | The first attempt fails with an error the target treats as recoverable, then a retry. | Any execution count other than one. Needs a recoverable failure: `fineract`. |

## A worked example

```console
$ pck run F1-S2 --target reference --n 3 --results results
C0     pass    3/3 trials executed exactly once with zero drift
F1-S3  pass    3/3 trials show a duplicate
F1-S2  holds   3/3 trials executed at most once with a definitive answer
results: results/<scenario>/reference-postgres-r1
$ echo $?
0
```

The controls ran first and both passed, so the scenario ran. Each line is one verdict, with its evidence.

## The result files

Every run writes one CSV file per control and scenario, at `<results>/<scenario>/<cell>/<run>.csv`. `<run>` is the run's start time in UTC, such as `20261203T133031Z`, shared by every file one `pck` command wrote. A file is written once and never changed.

```csv
intent_id,attempts,statuses,executions,drift,time_to_answer_ms,seed
84c5f3c5-f0bf-48fb-910b-5d75407451e0,2,timeout;201,1,0.00 EUR,5142,1516817606928530487
```

| Column | Meaning |
| --- | --- |
| `intent_id` | The business operation, logged before its first attempt. |
| `attempts` | How many attempts were sent. |
| `statuses` | Each attempt's outcome, `;`-separated: the HTTP status; `200-replayed` when the target marked the answer as served from its idempotency store; `timeout`; or `connection-failed`. A mark is the target's claim, never a verdict. |
| `executions` | How many times the ledger shows the operation executed, read by the oracle on a read-only connection. |
| `drift` | The sum over the operation's accounts of the difference between the actual and the expected balance change, with its currency. A duplicate transfer of 1.00 is a drift of 2.00. |
| `time_to_answer_ms` | From the first attempt to the first definitive answer; empty if none arrived within 60 s. |
| `seed` | The trial's seed. The same scenario, cell and run index give the same seed, and so the same intents and jitter. |

The row above reads: the first attempt timed out because the response was dropped after the commit, the retry was answered `201`, the ledger shows one execution, and nothing drifted.

## The summaries

`pck report <dir>` reads every result file under `<dir>` and judges each again with the same rules the run used, from the file alone. It writes both summaries and only reads the result files, so rebuilding replaces the summaries.

Runs are grouped by cell and run label: the files one `pck` command wrote together. If a control in a run failed, or is missing, every scenario of that run is shown as Void, whatever its own trials say.

### summary.md

One table per run:

| Scenario | n | Events | Rate | 95% interval | Statuses | Verdict |
| --- | ---: | ---: | ---: | --- | --- | --- |
| C0 | 3 | 0 | 0.000% | < 100.000% | 201 ×3 | Holds: 3/3 trials executed exactly once with zero drift |
| F1-S3 | 3 | 3 | 100.000% | 43.850% – 100.000% | 201 ×3, timeout ×3 | Holds: 3/3 trials show a duplicate |
| F1-S2 | 3 | 0 | 0.000% | < 100.000% | 201 ×3, timeout ×3 | Holds: 3/3 trials executed at most once with a definitive answer |

- **Events** are the trials in which the scenario's event occurred; **Rate** is events / n.
- **95% interval** is the Wilson interval, or, with zero events, the rule-of-three upper bound `< 3/n`, capped at 100%. Three trials bound almost nothing; the bound reaches 0.1% at 3,000.
- **Statuses** count every attempt's outcome over all trials, as the result files write it.
- **Verdict** is Holds, Refuted or Void, with its evidence. A refuted verdict names its first exception: the intent, its executions, drift, time to answer, and seed.

A scenario whose file has no trial, because the run stopped before it, is listed under its run's table without a verdict.

### summary.json

The same runs and numbers, for CI gates. Rates and bounds are proportions (`0.05`), not percentages.

```json
{"schemaVersion": 1, "runs": [{"cell": "reference-postgres-r1", "run": "20261203T133031Z", "scenarios": [
  {"id": "F1-S3", "n": 3, "events": 3, "rate": 1.0,
   "interval": {"method": "wilson", "lower": 0.4385029682449546, "upper": 1.0},
   "verdict": "holds", "evidence": "3/3 trials show a duplicate",
   "statuses": {"201": 3, "timeout": 3}}
], "stopped": []}]}
```

| Field | Meaning |
| --- | --- |
| `schemaVersion` | `1`. A new field keeps it; removing, renaming or changing the meaning of one raises it ([ADR-0031](../adr/0031-what-v1-promises-not-to-break.md)). |
| `runs[].cell`, `runs[].run` | The cell id and run label. |
| `runs[].scenarios[]` | One entry per control and scenario with at least one trial, controls first. |
| `id`, `n`, `events`, `rate` | As in `summary.md`. |
| `interval.method` | `wilson`, or `rule-of-three` with zero events, when `lower` is 0. |
| `interval.lower`, `interval.upper` | The 95% bounds. |
| `verdict` | `holds`, `refuted` or `void`. |
| `evidence` | The verdict's text, or a void run's reason. |
| `statuses` | Attempts per outcome label. |
| `runs[].stopped` | Scenarios whose file has no trial. |

A CI gate can fail a build on any `refuted` or `void` verdict, for example with `jq -e '[.runs[].scenarios[].verdict] | all(. == "holds")' results/summary.json`.

## Trust

- The verdict comes only from the ledger, read on a read-only connection, compared with the intent log. HTTP statuses are evidence, never the verdict.
- Faults fire on the target's commit, never after a fixed delay.
- Every image the kit runs is pinned by digest in `versions.lock`, and every result row carries its seed.
- The kit refuses any target not marked `TEST` or `STAGING`.

[How the kit works](../architecture/overview.md) shows each of these in diagrams.

## What stays stable

From v1.0, scenario IDs, the CLI's commands, flags and exit codes, the result files, `summary.json` and the YAML target schema do not change without a major version; `summary.md`'s layout and verdict wording may. [ADR-0031](../adr/0031-what-v1-promises-not-to-break.md) lists exactly what is promised, and tests pin each part of it.
