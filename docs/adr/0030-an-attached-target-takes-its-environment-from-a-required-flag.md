# ADR-0030: An attached target takes its environment from a required flag

- **Status**: Accepted
- **Date**: 2026-12-03
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #27, M3; invariant 7; `docs/PRODUCT.md` §12

## Context

Until now every target was containers its adapter started, so the runner marked it `TEST` and `EnvironmentGuard` had nothing to doubt. A `generic-rest` YAML with `start.url` attaches to an environment the kit did not start: a staging system, or by mistake a production one. The kit cannot tell which from the URL. §12 asked that the environment come from a required `--environment` flag, never a default (invariant 7).

## Decision

We will take the environment of an attached target from `--environment TEST|STAGING`, with no default:

- A target given by `start.url` without the flag is refused before anything is sent.
- `--environment PRODUCTION` is a usage error in the runner, before any adapter is loaded; `EnvironmentGuard` still refuses it in every adapter's `start`.
- A target pck starts itself is `TEST`, and its adapter refuses the flag rather than ignore it.
- The oracle of an attached target connects with `PCK_ORACLE_USER` and `PCK_ORACLE_PASSWORD` from pck's environment, a user that may only read; the YAML never holds credentials.

`EnvironmentGuard` itself is unchanged.

## Options Considered

- **Option A — a required flag, refused where it means nothing** (chosen): the person running pck states where it runs, every time, and a flag that would be ignored is an error rather than a false reassurance.
- **Option B — an `environment:` key in the YAML**: written once and then copied with the file, so a YAML for staging pointed at another URL would still say staging.
- **Option C — default to `STAGING` for an attached target**: a default is exactly what invariant 7 forbids.

## Consequences

- Every command against an attached target names its environment; scripts and CI jobs must pass the flag.
- The kit never stops an attached target, and never creates its oracle user: the environment's owner provides one with read access only.
- The cell id does not include the environment: a YAML file names one system, and its results stay in that file's cell.
