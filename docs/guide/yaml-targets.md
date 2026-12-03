# The YAML target reference

This guide is for anyone testing a REST system the kit has no code for. One YAML file, with the system's own Compose file or the URL of a running environment, is enough: `pck run F1-S2 --target generic-rest --config targets/<name>.yaml`. It documents every key, what the Compose file must provide, and what the kit refuses. [`targets/formance-ledger.yaml`](../../targets/formance-ledger.yaml) is the worked example throughout; [running pck and reading its results](running.md) covers the commands and the output, and [writing a code adapter](adapters.md) covers what YAML cannot.

The keys, placeholders and variables below are stable from v1.0 ([ADR-0031](../adr/0031-what-v1-promises-not-to-break.md)).

## What a YAML target can run

The controls, F1-S1, F1-S2 and F1-S4, and the seeded defect. F1-S5 to F1-S8 need capabilities only code can provide (a key purge, a crash point, a batch endpoint, a recoverable failure); on a YAML target they are refused before the controls, with exit 1.

## The file

The file's name names the cell: `targets/my-psp.yaml` writes to `my-psp-<db>-r1` ([ADR-0028](../adr/0028-a-yaml-targets-cell-is-named-after-its-file.md)). It must be lower-case letters, digits and hyphens, ending in `.yaml` or `.yml`. Unknown keys are refused, so a typo fails at load instead of silently using a default.

```yaml
start:
  compose: formance-ledger.compose.yml
  service: ledger
  port: 3068
operation:
  method: POST
  path: /v2/pck/transactions
  idempotencyHeader: Idempotency-Key
  replayedHeader: Idempotency-Hit
  account: world
  counterparty: "pck:dest"
  amount: "1.00"
  currency: EUR
  body: >-
    {"postings": [{"source": "{{account}}", "destination": "{{counterparty}}", "amount": {{amount_minor}},
    "asset": "{{currency}}/2"}], "metadata": {"intent_id": "{{intent_id}}"}}
oracle:
  service: postgres
  port: 5432
  datasource: jdbc:postgresql://{{host}}:{{port}}/ledger
  executions: >-
    SELECT metadata->>'intent_id' AS intent_id, count(*) AS executions
    FROM _default.transactions WHERE ledger = 'pck' AND reverted_at IS NULL GROUP BY 1
  balances: >-
    SELECT accounts_address AS account_id, (input - output) / 100.0 AS balance, 'EUR' AS currency
    FROM _default.accounts_volumes WHERE ledger = 'pck' AND asset = 'EUR/2'
```

### `start`

Exactly one of `compose` or `url`.

| Key | Required | Meaning |
| --- | --- | --- |
| `compose` | one of the two | The Compose file that starts the system, relative to the YAML file. |
| `service` | with `compose` | The Compose service attempts are sent to. |
| `port` | with `compose` | That service's container port. The Compose file must publish it. |
| `url` | one of the two | The base URL of a running environment, with `http` or `https` and an explicit port, such as `https://staging.example:443`. |

### `operation`

Every trial sends the same operation, with its own intent id.

| Key | Required | Meaning |
| --- | --- | --- |
| `method` | yes | The HTTP method, such as `POST`. |
| `path` | yes | The request path, resolved against the target's base URL. |
| `idempotencyHeader` | yes | The header that carries the idempotency key, such as `Idempotency-Key`. |
| `replayedHeader` | no | A header the target sets to `true` on an answer served from its idempotency store. Such answers are recorded as `200-replayed`. It is the target's claim, recorded as evidence, never used for the verdict. |
| `account` | yes | The account every operation debits; without a counterparty, the account it credits. |
| `counterparty` | no | The account a transfer credits. With it, the operation is a transfer; without it, a deposit to `account`. |
| `amount` | yes | The amount of every operation, `> 0`, such as `"1.00"`. Quote it, so YAML keeps it a decimal. |
| `currency` | yes | Its ISO 4217 code, such as `EUR` ([ADR-0029](../adr/0029-a-yaml-target-names-one-currency-and-its-balances-query-returns-it.md)). |
| `body` | yes | The request body, sent as `application/json`, with the placeholders below. |

| Placeholder | Replaced by |
| --- | --- |
| `{{intent_id}}` | The intent's UUID, such as `84c5f3c5-f0bf-48fb-910b-5d75407451e0`. |
| `{{amount}}` | The amount as written, such as `1.00`. |
| `{{amount_minor}}` | The amount in the currency's minor unit, such as `100`. |
| `{{currency}}` | The currency code, such as `EUR`. |
| `{{account}}` | `account`. |
| `{{counterparty}}` | `counterparty`, or nothing without one. |

Values are inserted as they are, so quote them in the template where JSON needs quotes.

**Carry the intent id somewhere the ledger keeps it, and that the target does not deduplicate on.** The oracle counts executions by it. If the target keeps that field unique, it deduplicates on its own and hides what the idempotency key does: Formance keeps a transaction's `reference` unique, so its YAML puts the intent id in the metadata instead.

**Keys.** An attempt with a key sends it in `idempotencyHeader`. An attempt without one, as in F1-S3, and every attempt under `--seeded-defect`, sends a fresh key instead of none. A target that requires a key still sees every such retry as new.

### `oracle`

The verdict comes only from these two queries, run on a read-only connection.

| Key | Required | Meaning |
| --- | --- | --- |
| `service` | with `start.compose` | The database's Compose service. |
| `port` | with `start.compose` | Its container port. The Compose file must publish it. |
| `datasource` | yes | The JDBC URL. With `start.compose`, `{{host}}` and `{{port}}` are replaced by the address Compose published; with `start.url`, it is the database's own URL, without placeholders. PostgreSQL (`jdbc:postgresql:`) and MariaDB (`jdbc:mariadb:`) are supported, and `--db` must match it. |
| `executions` | yes | How many times each intent executed. |
| `balances` | yes | Every account's balance. |

Both queries must be a single `SELECT` or `WITH` statement. That is a first check; the real guarantee is the connection, opened read-only, in a transaction that is rolled back after every query, as a database user that may only read.

**`executions`** returns the columns `intent_id` and `executions`:

- `intent_id` may be a UUID or a text column; it is matched as lower-case text. Rows for intents the run did not send are ignored, and several rows for one intent are added up.
- `executions` is an integer. Count what the system considers executed: exclude reversals, cancellations and failed rows, as `reverted_at IS NULL` does for Formance.
- The same query is the commit signal: an intent has committed once it counts at least one execution, read on the same read-only connection ([ADR-0027](../adr/0027-a-generic-rest-commit-is-the-executions-query-narrowed-to-one-intent.md)). Faults fire on that commit. Each read runs the whole query, so keep it cheap on a large ledger.

**`balances`** returns the columns `account_id` (text), `balance` (decimal) and `currency` (ISO 4217 code). A balance with more fraction digits than its currency allows is an error, not rounded. A single-currency ledger can return the currency as a constant, as Formance's does.

Drift is computed from these balances: the sum over `account` and `counterparty` of the difference between the actual and the expected change, the expected change being one execution of the operation.

## The Compose file

pck starts it with `docker compose` (Compose v2) under a project name made for the run, waits until every service is running and healthy (`up --wait`), and removes it with its volumes when the run ends ([ADR-0026](../adr/0026-generic-rest-targets-start-with-the-docker-compose-command.md)). It sets these variables for the file:

| Variable | Meaning |
| --- | --- |
| `PCK_ORACLE_USER` | The name of the database user the oracle connects as. |
| `PCK_ORACLE_PASSWORD` | Its password, made for this run. |
| `PCK_IMAGE_<NAME>` | Every image in `versions.lock`, by digest, its name upper-cased with `-` as `_`, such as `PCK_IMAGE_FORMANCE_LEDGER`. |

The file must:

1. **Publish** the ports `start.port` and `oracle.port` name, without fixing the host port, such as `ports: ["3068"]`. pck reads each with `docker compose port`.
2. **Report readiness with healthchecks.** pck sends the first attempt once every service is healthy. A service with no healthcheck counts as ready as soon as it runs.
3. **Create the oracle's user** with `PCK_ORACLE_USER` and `PCK_ORACLE_PASSWORD`, allowed to read the ledger's tables and nothing else, including tables the system creates after the user, as with `ALTER DEFAULT PRIVILEGES` on PostgreSQL.
4. **Never hold a credential of its own.** Passwords the system needs can be derived from `PCK_ORACLE_PASSWORD`; the database lives only as long as the run.

A one-shot setup step, such as creating a ledger, cannot be a service that exits: `up --wait` treats an exited container as a failure. Fold it into a healthcheck instead, as [`targets/formance-ledger.compose.yml`](../../targets/formance-ledger.compose.yml) does: the ledger service is healthy once its check has created the ledger, or found it already there.

Pin your images by digest, so a run can be repeated. The kit's own example targets take theirs from `versions.lock` through `PCK_IMAGE_<NAME>`.

## A running environment: `start.url`

To test an environment that is already running, such as staging, give `start.url` instead of `start.compose`, and the database's own JDBC URL as `oracle.datasource` ([ADR-0030](../adr/0030-an-attached-target-takes-its-environment-from-a-required-flag.md)).

```bash
export PCK_ORACLE_USER=pck_reader PCK_ORACLE_PASSWORD='…'
pck run F1-S2 --target generic-rest --config targets/my-psp-staging.yaml --environment STAGING --n 100
```

- `--environment TEST` or `--environment STAGING` is required, with no default. `PRODUCTION` is always refused.
- The oracle connects with `PCK_ORACLE_USER` and `PCK_ORACLE_PASSWORD` from pck's environment, never from the YAML. Give it a database user that may only read.
- pck never stops an environment it attached to, and never creates users in it.
- The trials leave their operations in the environment's ledger: every trial moves `amount` from `account`, and the controls and F1-S3 deliberately execute some twice.

## What is refused, and why

| Refused | Why |
| --- | --- |
| An unknown key, a missing required key, `amount <= 0`, an unknown currency | A typo must fail at load, not change the test. |
| Both or neither of `start.compose` and `start.url` | A target is started or attached to, never both. |
| A query that is not a single `SELECT` or `WITH` | The oracle only reads (invariant 1). |
| `--db` that does not match `oracle.datasource` | The cell would name a database the run never used. |
| `--replicas` or `--endpoint` | The YAML describes one operation, and the Compose file decides how the system runs. |
| `start.url` without `--environment`, or with `PRODUCTION` | The kit never runs against production, and cannot tell production from a URL (invariant 7). |
| `--environment` with `start.compose` | pck started it, so it is `TEST`; a flag that would be ignored is an error. |
| `start.url` without an explicit port, or `oracle.datasource` with placeholders | The fault proxy needs the port, and nothing fills the placeholders. |
| `start.url` without `PCK_ORACLE_USER` and `PCK_ORACLE_PASSWORD` | Credentials never go in the YAML. |

## Before your first run

1. Run the controls: `pck controls --target generic-rest --config targets/<name>.yaml --n 10`. A failed C0 means your queries or your system disagree with "exactly once, zero drift" with no fault at all; fix that before anything else. A failed F1-S3 means the oracle cannot see a duplicate: check that `executions` counts what a retry without a key creates.
2. Run the seeded defect: `pck run F1-S2 ... --seeded-defect --n 10` must be refuted (exit 4). If it holds, the target deduplicates on something other than the key, such as a unique reference carrying the intent id.
3. Then run the scenarios.
