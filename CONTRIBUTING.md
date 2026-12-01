# Contributing to Payment Correctness Kit

Thank you for helping. This kit makes claims about whether payment systems are correct, so contributions are held to a higher bar of evidence than usual. Please read this document before opening a pull request.

## Ground rules

1. **The oracle never trusts the system under test.** Verdicts come from the ledger and the client intent log only, never from API responses.
2. **Controls before claims.** A new scenario must state how its positive control proves the oracle can detect the failure it targets.
3. **Reproducible or it didn't happen.** Pin image digests, record seeds, and never hand-edit result files.
4. **No system-specific code in the core.** Anything that knows about one system belongs in an adapter.

## Developer Certificate of Origin (DCO)

All commits must be signed off. By signing off you certify the [Developer Certificate of Origin 1.1](https://developercertificate.org/): you wrote the change or have the right to submit it under the Apache License 2.0.

```bash
git commit -s -m "feat(oracle): report missed executions separately from duplicates"
```

This adds `Signed-off-by: Your Name <you@example.com>`. Pull requests with unsigned commits cannot be merged.

## AI-assisted contributions

AI-assisted changes are welcome and must be declared. Add these trailers to the commit:

```
AI-Assisted: true
AI-Tool: <tool-name>
```

You remain responsible for every line: understand it, test it, and sign it off.

## Workflow

1. Open an issue first for anything larger than a small fix, especially new scenarios or adapters.
2. Fork, create a branch named `type/short-description` (for example `feat/f1-s9-key-expiry`).
3. Follow [Conventional Commits](https://www.conventionalcommits.org/): `feat`, `fix`, `docs`, `test`, `refactor`, `build`, `ci`, `chore`.
4. Run `./gradlew check` locally. It must pass, including the controls against the `reference` target.
5. Open a pull request using the template and fill in every section.

## Releases

Each milestone in `docs/PRODUCT.md` §10 is one version: M1 `v0.1.0`, M2 `v0.2.0`, M3 `v0.3.0`, M4 `v1.0.0`. Studies pin the kit by its tag, so a tag is permanent: it is never moved or deleted, and a mistake gets a new patch version.

1. Every issue of the milestone is closed and CI is green on `main`.
2. A release commit on `main`, `chore(release): <version>`: the version in `build-logic/src/main/kotlin/pck.java-conventions.gradle.kts` loses `-SNAPSHOT`, and `CHANGELOG.md` renames `[Unreleased]` to `[<version>] - <date>` and opens a new, empty `[Unreleased]`. Anyone may prepare it, Claude Code included.
3. CI is green on the release commit.
4. The maintainer creates a signed, annotated tag `v<version>` on that commit (`git tag -s v0.1.0 -m "v0.1.0"`), pushes it, publishes a GitHub release from it with the version's CHANGELOG section, and closes the milestone. Only the maintainer creates tags and releases.
5. The next commit, `chore(release): start <next>-SNAPSHOT`, sets the next milestone's version with `-SNAPSHOT`.

## Proposing a scenario

A scenario proposal must include:

- **ID and family** (for example `F1-S9`)
- **Question:** one sentence, answerable yes/no from the ledger
- **Fault model:** what is injected, and which commit event triggers it
- **Prediction for the reference system** and why
- **Positive control:** how we know the oracle would detect the failure
- **Metrics:** which of duplicates, missed executions, drift or time-to-answer it reports

## Writing an adapter

Prefer the `generic-rest` YAML adapter. Write a Java adapter only when YAML cannot express the target (for example, non-HTTP transports or multi-step operations). An adapter must:

- implement the `TargetAdapter` interface in `pck-core` and nothing else from the core's internals;
- supply read-only oracle queries; the oracle connection must never write;
- include an integration test that runs `C0` and `F1-S3` against the target.

## Code style

- Java 21. Prefer records and sealed interfaces for domain types.
- Formatting is enforced by Spotless; run `./gradlew spotlessApply`.
- Public types need Javadoc that states the contract, not the implementation.
- No new runtime dependency without an issue that justifies it.

## Licence

By contributing, you agree that your contributions are licensed under the [Apache License 2.0](LICENSE).
