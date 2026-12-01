# ADR-0005: The reference target's image is published to GHCR and pinned by digest

- **Status**: Accepted
- **Date**: 2026-12-01
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #2, M1; invariant 5

## Context

Image versions come from `versions.lock` (invariant 5), and the study must be reproducible by outsiders. `codeaiforge/java-payment-service` published no container image: its CI verified the code, and its compose file built the image from the Dockerfile.

## Decision

We will run the reference target from `ghcr.io/codeaiforge/java-payment-service`, which that repository's CI now publishes for every verified commit on `main` (tagged with the commit SHA and `main`), and pin it by digest in `versions.lock`, as every other image the kit runs.

## Options Considered

- **Option A — publish to GHCR, pin the digest** (chosen): exactly what invariant 5 asks; outsiders pull the same bytes; starting a run needs no build. Needs a job in the other repository and a public package.
- **Option B — build from git at a pinned commit**: self-contained, but the first build takes minutes, and its base images and Maven dependencies float, so two machines do not run byte-identical images.

## Consequences

- `java-payment-service` gained an `image` job after `verify` on pushes to `main` (commit `6fd3fe8`), with `packages: write` and its Docker actions pinned to SHAs.
- The GHCR package must be public, or every machine and CI run needs a registry login.
- Moving the reference target to a newer commit is a one-line change to `versions.lock`, visible in review.
