# ADR-0011: The Fineract images are built in the study repository and pinned by digest

- **Status**: Accepted
- **Date**: 2026-12-01
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #11, M2; invariants 5 and 6

## Context

The Apache Fineract® study runs `apache/fineract` at commit `a7ba25277839265ffba896562533a0789daa4db6` (study `PROTOCOL.md` §3). Apache's CI publishes `apache/fineract:<full sha>` for most commits on `develop`, but not for this one: it was merged in a burst of about ten merges within minutes. The nearest published image, `22eeb26`, differs only in two unit-test files. Published images bundle only the PostgreSQL driver, and the study also runs MariaDB. The seeded-defect control needs a second build with the study's `patches/break-idempotency.patch` applied (`PROTOCOL.md` §7), which nobody publishes. The reference image was settled the same way in ADR-0005.

## Decision

We will build both Fineract images in `codeaiforge/idempotency-study-fineract`, with Fineract's own Jib build (`:fineract-provider:jib`) at the pinned commit, and the MariaDB driver added to the image:

- `ghcr.io/codeaiforge/fineract:<sha>`, the build under test;
- `ghcr.io/codeaiforge/fineract:<sha>-seeded-defect`, the same build with the patch applied.

The kit pins both by digest in `versions.lock` as `fineract` and `fineract-seeded-defect`, read through `VersionsLock`, as for every other image.

## Options Considered

- **Option A — build both in the study repository** (chosen): the image is built from the exact commit §3 names; both images come from one pipeline and differ only by the patch, so the seeded-defect control compares like with like; both databases are served by one image. We own a build workflow and the published packages, and a build is not bit-for-bit reproducible, so the digest, not the recipe, is what is pinned.
- **Option B — Apache's `22eeb26` image, plus our seeded-defect build**: no build for the image under test, and the runtime code is the same. But it is not built from the pinned commit (a §3 amendment), the MariaDB driver must be mounted at start, and the two images come from different pipelines, so the control no longer differs by the patch alone.

## Consequences

- The study repository gains a build workflow (its `env/build.sh`, `PROTOCOL.md` §9 step 1), which publishes both images to GHCR, public, as for the reference image.
- `versions.lock` gains `fineract` and `fineract-seeded-defect`; the study's `env/versions.lock` records the same digests.
- `FineractAdapter` chooses the seeded-defect image when its idempotency bypass is requested (#14), so seeded-defect mode on Fineract means a different image, not a switch inside one.
- The kit's code still names no image: adapters read `versions.lock` (invariant 6).
