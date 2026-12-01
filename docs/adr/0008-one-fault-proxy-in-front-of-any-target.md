# ADR-0008: One fault proxy in pck-faults sits in front of any target

- **Status**: Accepted
- **Date**: 2026-12-01
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #3, M1; invariants 4 and 6

## Context

The lost-response fault (#3) needs Toxiproxy between the client and the target, so that a response can be dropped after the target committed (ADR-0002). The contracts did not allow it: `TargetAdapter.send` always sent to `TargetHandle.baseUri()`, and `ToxiproxyFaultInjector` expected a Toxiproxy container that nothing created. Targets differ in how they run: the reference adapter starts containers on its own network, and later targets may be attached by URL (staging, M3).

## Decision

We will run one Toxiproxy, owned by `pck-faults` (`FaultProxy`), in front of whatever base URI a target exposes. A target on this machine is reached through Testcontainers' host-port forwarding; a remote one directly. `TargetAdapter.send` takes the endpoint to send to: the target's own base URI, or the proxy's. The image is pinned in `versions.lock`, which moves into `pck-core` so every module reads the same file.

The lost response is a Toxiproxy `timeout` toxic with timeout 0 on the downstream direction: the request reaches the target, and the response is dropped until the toxic is removed. `FaultInjector.awaitTriggered` then waits on the commit signal, so a trial counts as "lost after commit" only once the commit was observed (ADR-0002).

## Options Considered

- **Option A — one proxy in `pck-faults`** (chosen): fault code exists once; adapters know nothing about faults; works for targets attached by URL. The forwarding sidecar adds a hop for local targets.
- **Option B — each adapter runs its proxy**: a direct path on the adapter's own network, but every adapter repeats the wiring, `TargetHandle` gains a fault-proxy endpoint, and a target attached by URL needs its own arrangement.

## Consequences

- `TargetAdapter.send(target, endpoint, operation, keyPolicy, timeout)`: every adapter changes; README and `docs/PRODUCT.md` §5 describe the endpoint.
- `FaultInjector` gains `awaitTriggered(timeout)`. `ToxiproxyFaultInjector` takes a `FaultProxy` and a `CommitSignal`.
- `versions.lock` ships in `pck-core`'s jar, read through `VersionsLock`; adapters and `pck-faults` no longer read it themselves.
- One proxy serves one trial at a time: the toxic drops every response through it while armed, so concurrent faulted trials need one proxy each.
- `DelayBeyondTimeout` and `KillProcessAfterClaim` stay unimplemented until a scenario needs them (M2).
