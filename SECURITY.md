# Security Policy

## Reporting a vulnerability in this kit

Do **not** open a public issue. Report it privately, preferably through GitHub: on the repository's **Security** tab, click **Report a vulnerability** ([direct link](https://github.com/codeaiforge/payment-correctness-kit/security/advisories/new)). The report stays private between you and the maintainers until it is disclosed. If you cannot use GitHub, email **[security@codeaiforge.com](mailto:security@codeaiforge.com)** with the subject `SECURITY: payment-correctness-kit`. Either way, include:

- affected version or commit,
- a description of the issue and its impact,
- steps to reproduce.

You will receive an acknowledgement within 5 working days. We will agree a disclosure date with you; the default is 90 days after the report or when a fix is released, whichever comes first.

## Findings about other systems

The kit can reveal behaviour in the systems it tests that could let someone move, duplicate or lose funds. If you find such behaviour in a third-party system:

1. **Do not publish it** in issues, pull requests, results or reports in this repository.
2. Report it privately to that system's maintainers through their security process (for Apache projects: security@apache.org).
3. Publish only after the maintainers have resolved it or agreed to disclosure.

Results that show documented or intended behaviour (for example, no protection when a client sends no idempotency key) are not vulnerabilities and may be published.

## Safe use

Run the kit against test or staging environments only. Fault injection and crash scenarios kill processes and drop traffic; never point the kit at production.

## Supported versions

Until v1.0, only the latest commit on `main` receives fixes. From v1.0, the latest minor version of the latest major version does, as a new patch version; a tag is never moved.
