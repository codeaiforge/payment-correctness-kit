# ADR-0017: Fineract replicas sit behind HAProxy at every replica level

- **Status**: Accepted; its start order is superseded by [ADR-0025](0025-fineract-replicas-start-one-at-a-time.md)
- **Date**: 2026-12-01
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #17, M2; invariants 4, 5 and 6

## Context

The study runs Apache Fineract® with 1 and 3 replicas "behind an HAProxy round-robin load balancer" (`PROTOCOL.md` §3), so a same-key retry may reach a different instance than its first attempt. The fault proxy sits in front of any target's base URI (ADR-0008), and the commit and claim signals read the shared database (ADR-0015). Only an adapter knows how to start its own service.

## Decision

We will start the replicas and HAProxy inside `FineractTarget`: N Fineract instances on the shared PostgreSQL (the first migrates the tenant, the others then start together), behind HAProxy round robin, pinned by digest in `versions.lock`. HAProxy fronts the target at **every** level, one replica included, and `baseUri()` is HAProxy's. Its server timeouts (120 s) are far beyond the client's 5 s, so it never answers in Fineract's place, and it retries only connections that failed before a request was sent.

## Options Considered

- **Option A — HAProxy in the Fineract target, at every level** (chosen): cells with one and three replicas differ in the replicas alone, not also in an extra hop; the fault proxy, the oracle and the signals are unchanged.
- **Option B — HAProxy only for three replicas**: one container less for r1 cells, but r1 and r3 then differ in two ways, and a difference between them could come from the load balancer.
- **Option C — a shared load balancer in `pck-faults`**: reusable, but adapters may not use `pck-faults` in main code, and starting the replicas stays the adapter's job anyway.

## Consequences

- `pck --replicas 3` is passed to the adapter as `replicas`; the reference target refuses anything but 1.
- A run's start takes about a minute longer per extra replica. Measured: three replicas and a 7-account pool started and served six deposits and their retries in 114 s.
- HAProxy's statistics (`stot` per server) show which replicas served traffic; the integration test reads them.
- F1-S6 kills a replica: HAProxy's health checks then route around it, which is the condition H6 measures with replicas (#15).
