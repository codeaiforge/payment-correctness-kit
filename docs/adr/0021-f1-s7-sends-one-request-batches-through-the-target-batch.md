# ADR-0021: F1-S7 sends two one-request batches through the target's own batch, and records the request's status

- **Status**: Accepted
- **Date**: 2026-12-02
- **Deciders**: Dimitris Sofianos (maintainer)
- **Trace**: #22, M2; invariants 1, 2 and 6

## Context

F1-S7 sends the same key inside two batches at once, each run in one enclosing transaction; the Fineract study's H7 predicts exactly one execution, the other batch rolled back, and cannot predict from the code how the losing batch is answered (its `docs/code-reading.md` §7). A batch request is target-specific, so the scenario cannot build it (invariant 6), and the reference service has no batch. Apache Fineract®'s Batch API (`POST /batches?enclosingTransaction=true`) answers HTTP 200 with one status per request in its body, also when it rolled the batch back.

## Decision

We will make the batch an optional target capability, `TargetAdapter.batch(target)`, returning a `Batch` whose `send(endpoint, operation, keyPolicy, timeout)` sends one batch holding the operation as its only request, with the key on that request. F1-S7 sends two such batches for the trial's intent at once, through the `AttemptGate`, and retries neither; its event is any execution count other than one. Each attempt's outcome is the status the target gave the request inside the batch, not the envelope's 200, so the losing batch's answer is on record; the verdict lists every status seen and how often. On a target without a batch, `pck` refuses F1-S7 before the controls (exit 1).

Each outcome also records whether the target marked the answer as served from its idempotency store (`HttpOutcome.replayed`, written `200-replayed`), so a batch that was replayed is told apart from one that was rolled back. The Fineract adapter reads the batch's response body for the request's status and its `x-served-from-cache` header and nothing else, and reads that header on single requests too; bodies are still never stored or logged. If the envelope is not 200, or holds no status, the envelope's status is recorded.

## Options Considered

- **Option A — one-request batches, the request's status recorded** (chosen): the smallest batch that tests H7's claim, and the answer the client would act on.
- **Option B — batches with a second, unrelated request**: closer to how batches are used, but a failure of the other request would roll the batch back for a reason F1-S7 does not ask about.
- **Option C — record the envelope's status**: Fineract answers 200 to both batches, so the losing batch's answer, which the issue asks for, would be lost.

## Consequences

- Through the CLI with n = 5 on a repayment cell: every trial executed once, F1-S7 holds; in every trial one batch was answered 200 and the other `200-replayed`. The second batch found the first already processed and was replayed: no batch was rolled back, so the rollback at commit that H7 describes was not reached at this n.
- The study's H7 counts executions only; the recorded statuses answer its open point on the losing batch's answer.
- The answer is read from Fineract's body with a pattern, not a JSON parser: no new dependency, but only the first `statusCode` is read, which is the only request's.
- F1-S7 does not run on the reference target, as the study does not ask it to.
