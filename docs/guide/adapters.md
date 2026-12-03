# Writing a code adapter

This guide is for developers adding a target the YAML adapter cannot describe: one that needs a signed token, several requests per operation, or any scenario beyond F1-S1, F1-S2 and F1-S4. It covers the `TargetAdapter` contract, each optional capability and the scenario that needs it, how the runner finds an adapter, and the rules the build enforces. The reference adapter, `pck-adapter-reference`, is the worked example. If your system fits [a YAML file](yaml-targets.md), write that instead: it needs no code.

## Where an adapter lives

An adapter is a Gradle module of its own, `pck-adapter-<name>`, in package `com.codeaiforge.pck.adapter.<name>`. Copy `pck-adapter-reference/build.gradle.kts` as a start:

```kotlin
plugins { id("pck.library-conventions") }

dependencies {
    api(project(":pck-core"))
    implementation(project(":pck-oracle"))
    implementation(platform(libs.testcontainers.bom))
    implementation(libs.testcontainers.postgresql)
    implementation(libs.postgresql)
}
```

An adapter may depend on `pck-core`, `pck-oracle`, Testcontainers, the target database's JDBC driver, and the target's own client library if it needs one ([ADR-0006](../adr/0006-adapters-may-use-testcontainers-and-the-target-jdbc-driver.md)). Ask before adding anything else.

Register it in three places:

1. `settings.gradle.kts`: add `"pck-adapter-<name>"` to the `include(...)` list.
2. `src/main/resources/META-INF/services/com.codeaiforge.pck.core.target.TargetAdapter`: one line, the adapter's class name.
3. `pck-runner/build.gradle.kts`: `runtimeOnly(project(":pck-adapter-<name>"))`. The runner never compiles against an adapter; it finds it at run time by `name()`, through `ServiceLoader` ([ADR-0009](../adr/0009-the-runner-finds-adapters-by-name-through-serviceloader.md)).

Then `pck run F1-S2 --target <name>` finds it, and `pck run ... --target bogus` lists it among the available targets. An adapter outside this repository is not supported yet: the installed `pck` loads the adapters built into it.

## The contract

`com.codeaiforge.pck.core.target.TargetAdapter` has a no-argument constructor (for `ServiceLoader`) and these methods:

| Method | Must |
| --- | --- |
| `name()` | Return the name `--target` selects, lower-case, such as `reference`. It starts the cell id. |
| `start(TargetConfig)` | Call `EnvironmentGuard.requireNonProduction(config)` first. Refuse, with `IllegalArgumentException`, every property it cannot honour, before starting anything: the runner reports that as a usage error (exit 1). Then bring the target up, wait until it serves requests, and return a `TargetHandle`. |
| `operation(handle, intentId)` | Return a valid operation for this target: accounts it knows and an amount it accepts, carrying `intentId` ([ADR-0010](../adr/0010-the-adapter-supplies-the-operation-a-scenario-sends.md)). Scenarios know no target, so they take operations only from here. It may hand out a fresh account on every call. |
| `send(handle, endpoint, operation, keyPolicy, timeout)` | Send one attempt to `endpoint`, which may be the fault proxy rather than the target, and return what was observed: `HttpOutcome(status, latency, replayed)`, `TimedOut`, or `ConnectionFailed`. Never throw for a failed request; never decide from the response whether the operation executed. |
| `oracle(handle)` | Return a `LedgerOracle` over the target's ledger, on a read-only connection. Use `pck-oracle`'s `JdbcLedgerOracle` ([ADR-0007](../adr/0007-adapters-use-pck-oracle-for-read-only-jdbc.md)). |
| `commitSignal(handle)` | Return a `CommitSignal` that reports once an intent's execution is committed. Faults fire on it. Use `JdbcCommitSignal` with a query that has one `?`, the intent id, and returns a row once the intent has committed ([ADR-0002](../adr/0002-reference-commit-signal-reads-the-committed-row.md)). |
| `close()` | Release the adapter's own resources, such as its HTTP client. The handle's `close()` stops the target. |

The runner passes these properties in `TargetConfig.properties()`, derived from the cell flags:

| Property | From | Notes |
| --- | --- | --- |
| `trials` | `--n` | How many operations the run will ask for: both controls and the scenario. Useful to create accounts up front. |
| `db` | `--db` | `postgres` unless given. |
| `replicas` | `--replicas` | `1` unless given. |
| `endpoint` | `--endpoint` | Only if given. |
| `config` | `--config` | Only if given. |
| `environment` | `--environment` | Only if given. A target your adapter starts is `TEST`: refuse it. |

Refuse what you cannot honour rather than ignore it: an ignored flag would name a cell after something the run never did.

### Keys

`send` takes a `KeyPolicy`:

| Policy | Send |
| --- | --- |
| `SameKey(key)` | `key`, in the target's idempotency header. |
| `ReusedKeyDifferentPayload(key, originalIntent)` | `key`, with this operation's payload (F1-S4). |
| `NoKey` | No key. If the target refuses requests without one, send a fresh key on every attempt instead, as the reference adapter does ([ADR-0003](../adr/0003-reference-nokey-sends-a-fresh-key-per-attempt.md)). |

### The ledger

The oracle needs two read-only queries:

- **executions**: columns `intent_id` (UUID or text) and `executions` (integer). Carry the intent id somewhere the target stores with each execution and does not keep unique; Fineract carries it as the payment's `receiptNumber`, because it keeps `externalId` unique ([ADR-0012](../adr/0012-fineract-intent-id-travels-as-the-receipt-number.md)). Count only what the target considers executed: leave out reversals and failures.
- **balances**: columns `account_id`, `balance` (decimal) and `currency` (ISO 4217).

Connect as a database role that may only read, created when the target starts, with a password made for the run. `JdbcLedgerOracle` and `JdbcCommitSignal` also open every connection read-only, in a transaction rolled back after each query. The adapter never writes to the target's database.

## Optional capabilities

Each scenario beyond F1-S1, F1-S2 and F1-S4 needs something only the target can provide. Return it from the matching method on `TargetAdapter`; the default is `Optional.empty()`, and a scenario whose capability is missing is refused before the controls, with exit 1.

| Method | Returns | Needed by | What it must do |
| --- | --- | --- | --- |
| `idempotencyBypass()` | `IdempotencyBypass` | `--seeded-defect` | `enable()` switches the target's idempotency protection off, so F1-S2 is refuted and proves the oracle sees duplicates on this target. A fresh key on every attempt is enough. A target whose defect is a separate build switches before `start` and refuses `enable()` afterwards. |
| `crashPoint(handle)` | `CrashPoint` | F1-S6 | `hold(operation)` holds the target between its claim and its outcome; `awaitClaim` reports the claim; `killClaimant` kills the process holding it, and only that one, restarts it, and returns once it serves again ([ADR-0018](../adr/0018-a-crash-point-kills-the-claimant-inside-a-held-window.md)). The hold must come from the target's own state, such as a lock, never a delay. |
| `keyPurge(handle)` | `KeyPurge` | F1-S5 | `purge(intent, timeout)` makes the target forget its processed keys through its own mechanism, never by moving clocks or writing to its database, and returns once the intent's stored key is gone ([ADR-0020](../adr/0020-f1-s5-runs-only-where-the-target-purges-its-own-keys.md)). |
| `batch(handle)` | `Batch` | F1-S7 | `send` sends the operation as the only request of a batch the target runs in one enclosing transaction, and returns the status the target gave that request, not the envelope's ([ADR-0021](../adr/0021-f1-s7-sends-one-request-batches-through-the-target-batch.md)). |
| `recoverableFailure(handle)` | `RecoverableFailure` | F1-S8 | `arm(operation)` puts the target in a state where the operation fails with an error the target itself lists as recoverable, through its own API; closing the result restores the state ([ADR-0023](../adr/0023-f1-s8-fails-the-payment-through-the-target-own-account-state.md)). |

The Fineract adapter implements all five; the reference adapter, the bypass and the crash point.

## Rules the build enforces

`pck-architecture-tests` runs these ArchUnit rules in `./gradlew build`. Do not weaken them; change the adapter.

| Rule | Means |
| --- | --- |
| Nothing but adapters knows adapters | The core modules (`pck-core`, `pck-faults`, `pck-oracle`, `pck-scenarios`, `pck-runner`, `pck-report`) never import an adapter. They know no target (invariant 6). |
| Adapters are independent | No adapter imports another. |
| Internals stay in their module | No module imports another module's `..internal..` packages. |
| Only seeded randomness | No `UUID.randomUUID()`, `Math.random()` or `new Random()`. Credentials made for a run come from `SecureRandom`. |
| Time only from an injected clock | No `Instant.now()`, `LocalDateTime.now()` or `System.currentTimeMillis()`. Measuring a latency with `System.nanoTime()` is fine. |
| No `double` in the model | Money is `BigDecimal` with a currency. |

And by convention, checked in review:

- Never log a request or response body: they may hold account data. Discard response bodies unread unless the adapter needs a field from them.
- No secrets in the repository: credentials are made per run, or read from the environment.
- Images the adapter starts are pinned by digest in `versions.lock` and read with `VersionsLock.image(name)`.

## Testing an adapter

- **Unit tests** next to the code: the request the adapter builds, how it refuses properties, how it reads a status.
- **Integration tests** in `src/integrationTest`, with Testcontainers: the target starts, `send` reaches it, the oracle counts one execution and the commit signal fires.
- **Through the runner**, in `pck-runner/src/integrationTest`: both controls pass on the target, each scenario it supports reaches a verdict, and F1-S2 under `--seeded-defect` is refuted. Every new scenario on a target needs that seeded-defect proof that the oracle detects the failure it targets.

Then add the target to `docs/architecture/overview.md` (§6, the targets at run time), the README, and `docs/PRODUCT.md`.
