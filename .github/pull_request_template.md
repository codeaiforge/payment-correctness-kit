## What and why

<!-- One or two sentences: what changes and why. Link the issue. -->

Closes #

## Type

- [ ] Scenario (new or changed)
- [ ] Adapter
- [ ] Oracle / statistics / controls / environment guard (**high risk** — needs human review)
- [ ] Runner / report / CLI
- [ ] Documentation / build / CI

## Evidence

<!-- How do we know it works? Commands run, results, controls status. -->

- [ ] `./gradlew check` passes locally
- [ ] Controls (C0, F1-S3) pass on the `reference` target
- [ ] New scenario: seeded-defect test proves the oracle detects the targeted failure

## Checklist

- [ ] Commits signed off (DCO)
- [ ] `AI-Assisted:` trailer present where applicable
- [ ] README / docs/PRODUCT.md updated if a scenario, CLI flag, output column or adapter contract changed
- [ ] CHANGELOG.md updated under [Unreleased]
- [ ] No secrets, no third-party vulnerability details
