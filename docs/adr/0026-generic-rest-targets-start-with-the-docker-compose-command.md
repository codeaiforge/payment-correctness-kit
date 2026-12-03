# ADR-0026: Generic-rest targets start with the docker compose command

- **Status**: Accepted
- **Date**: 2026-12-03
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #25, M3; invariants 1, 5, 7

## Context

A `generic-rest` target is a system the kit has no code for: its YAML names a Compose file that starts it. The kit must start that file, find where the service and its database listen, give the oracle a read-only database user, and remove everything afterwards. The credentials must not be in the repository, and the kit's own example targets must take their images from `versions.lock` (invariant 5).

## Decision

We will run the `docker compose` command (Compose v2), under a project name made for the run: `up --detach --wait` to start, `port` to read each published port, and `down --volumes` to remove it. The kit passes the Compose file `PCK_ORACLE_USER` and `PCK_ORACLE_PASSWORD`, a password made for the run, which the file must use to create a user with read access only, and `PCK_IMAGE_<NAME>` for every image in `versions.lock`. The Compose file publishes the ports the YAML names; readiness is the file's own healthchecks.

## Options Considered

- **Option A — the `docker compose` command** (chosen): Compose's own semantics, healthchecks included, and no image the kit does not pin; needs Compose v2 installed where `pck` runs, as GitHub's runners have it.
- **Option B — Testcontainers' `ComposeContainer`**: reaches services through an ambassador container whose image `versions.lock` does not pin, and runs its own wait strategies beside the file's healthchecks.
- **Option C — the YAML names each container, started with Testcontainers**: a second, smaller Compose language to document and maintain.

## Consequences

- A target's Compose file is the one place that says how it starts; the same file runs it outside the kit.
- A Compose file written for the kit must create the oracle's user from the variables, as `targets/formance-ledger.compose.yml` does.
- The published address is read as `localhost`; a remote `DOCKER_HOST` is not supported yet.
- A user's own Compose file pins its own images; only the kit's example targets take theirs from `versions.lock`.
