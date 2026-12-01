/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.scenarios;

import com.codeaiforge.pck.core.intent.AttemptGate;
import com.codeaiforge.pck.core.model.AccountRef;
import com.codeaiforge.pck.core.model.Attempt;
import com.codeaiforge.pck.core.model.AttemptOutcome;
import com.codeaiforge.pck.core.model.AttemptOutcome.HttpOutcome;
import com.codeaiforge.pck.core.model.Intent;
import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.model.KeyPolicy;
import com.codeaiforge.pck.core.model.Money;
import com.codeaiforge.pck.core.model.Operation;
import com.codeaiforge.pck.core.model.OperationKind;
import com.codeaiforge.pck.core.model.ScenarioId;
import com.codeaiforge.pck.core.scenario.TrialContext;
import com.codeaiforge.pck.core.scenario.TrialResult;
import com.codeaiforge.pck.core.target.LedgerOracle;
import com.codeaiforge.pck.faults.Fault;
import com.codeaiforge.pck.faults.FaultInjector;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Currency;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * One trial's bookkeeping, shared by every scenario: the intent is logged before anything is sent (invariant 2),
 * attempts go only through the {@link AttemptGate}, and executions and drift come only from the ledger (invariant 1).
 *
 * <p>Drift is the sum over every account of |actual change − expected change| in the operation's currency, where the
 * expected change is one execution of the logged intent: zero when it executed exactly once, twice the amount for each
 * duplicate transfer (one debit and one credit too many), and twice the amount if it never executed. Trials run one at
 * a time, so no other operation moves a balance in between.
 *
 * <p>Every attempt has the same client timeout, {@link #CLIENT_TIMEOUT}. Retries follow one policy, {@link
 * #retryUntilDefinitive()}. The time to a definitive answer runs from the earliest attempt to the arrival of the first
 * {@linkplain AttemptOutcome#definitive() definitive} response, and is empty if none arrived within {@link
 * TrialResult#ANSWER_WITHIN}.
 */
final class Trial {

    /** The client timeout of every attempt, held constant across scenarios (PRODUCT.md §6, rule 8). */
    static final Duration CLIENT_TIMEOUT = Duration.ofSeconds(5);

    /** How long a lost-response trial waits for the target's commit to be observed. */
    static final Duration COMMIT_TIMEOUT = Duration.ofSeconds(10);

    /** The retry policy: at most this many attempts per intent, the first included. */
    static final int MAX_ATTEMPTS = 5;

    /** The retry policy: the backoff before the k-th retry is drawn uniformly from [0, base × 2^(k−1)). */
    static final Duration BACKOFF_BASE = Duration.ofMillis(100);

    private final TrialContext context;
    private final Intent intent;
    private final LedgerOracle oracle;
    private final Map<AccountRef, Money> before;
    private final AttemptGate gate;
    private final List<Attempt> attempts = new ArrayList<>();

    private Trial(TrialContext context, Intent intent, LedgerOracle oracle, Map<AccountRef, Money> before) {
        this.context = context;
        this.intent = intent;
        this.oracle = oracle;
        this.before = before;
        this.gate = new AttemptGate(context.intentLog(), context.clock());
    }

    /** Draws the intent id from the trial's seed, reads every balance, then logs the intent. */
    static Trial begin(TrialContext context, Function<IntentId, KeyPolicy> keyPolicy) {
        IntentId id = IntentId.random(context.random());
        Operation operation = context.adapter().operation(context.target(), id);
        if (operation.kind() != OperationKind.TRANSFER) {
            // ponytail: expected changes are defined for transfers only; other kinds arrive with the Fineract adapter
            // (M2).
            throw new IllegalStateException("only TRANSFER operations are supported yet: " + operation.kind());
        }
        LedgerOracle oracle = context.adapter().oracle(context.target());
        Map<AccountRef, Money> before = oracle.balances();
        Intent intent =
                new Intent(operation, keyPolicy.apply(id), context.clock().instant());
        context.intentLog().record(intent);
        return new Trial(context, intent, oracle, before);
    }

    IntentId intentId() {
        return intent.intentId();
    }

    /** Sends the next attempt to the context's endpoint. */
    Attempt send(Duration timeout) {
        Attempt attempt = permit(attempts.size() + 1, timeout);
        attempts.add(attempt);
        return attempt;
    }

    /**
     * Sends the first attempt with its response dropped, then waits for the target's commit before removing the fault
     * (invariant 4).
     *
     * @return whether the commit was observed within {@link #COMMIT_TIMEOUT}
     */
    boolean sendWithResponseLost(FaultInjector faults) {
        faults.arm(new Fault.LostResponseAfterCommit(), intentId());
        try {
            send(CLIENT_TIMEOUT);
            return faults.awaitTriggered(COMMIT_TIMEOUT);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while waiting for the commit", e);
        } finally {
            faults.disarm();
        }
    }

    /**
     * Retries until the last attempt was answered definitively or {@link #MAX_ATTEMPTS} were sent. Before each retry
     * the client backs off exponentially with full jitter, the jitter drawn from the trial's seeded random so a seed
     * reproduces its waits.
     */
    void retryUntilDefinitive() {
        while (attempts.size() < MAX_ATTEMPTS && !attempts.getLast().outcome().definitive()) {
            long bound = BACKOFF_BASE.toMillis() << (attempts.size() - 1);
            backOff(Duration.ofMillis(context.random().nextLong(bound)));
            send(CLIENT_TIMEOUT);
        }
    }

    // ponytail: a real wait, as the client under study would; client backoff, never a fault trigger (invariant 4).
    private static void backOff(Duration wait) {
        try {
            Thread.sleep(wait);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while backing off", e);
        }
    }

    /**
     * Sends {@code n} attempts at once. Each waits on one start signal, so they reach the target together rather than
     * one after another; they are recorded in attempt-number order.
     */
    List<Attempt> sendConcurrently(int n, Duration timeout) {
        int first = attempts.size() + 1;
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Attempt>> sending = new ArrayList<>(n);
        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < n; i++) {
                int number = first + i;
                sending.add(threads.submit(() -> {
                    start.await();
                    return permit(number, timeout);
                }));
            }
            start.countDown();
        }
        List<Attempt> sent = sending.stream().map(Trial::sent).toList();
        attempts.addAll(sent);
        return sent;
    }

    private Attempt permit(int number, Duration timeout) {
        return gate.permit(
                intentId(),
                number,
                () -> context.adapter()
                        .send(context.target(), context.endpoint(), intent.operation(), intent.keyPolicy(), timeout));
    }

    private static Attempt sent(Future<Attempt> attempt) {
        return switch (attempt.state()) {
            case SUCCESS -> attempt.resultNow();
            case FAILED ->
                throw attempt.exceptionNow() instanceof RuntimeException e
                        ? e
                        : new IllegalStateException("attempt failed", attempt.exceptionNow());
            default -> throw new IllegalStateException("attempt did not finish: " + attempt.state());
        };
    }

    /** Asks the ledger what happened. */
    TrialResult end() {
        Instant firstSent =
                attempts.stream().map(Attempt::sentAt).min(Instant::compareTo).orElseThrow();
        Optional<Duration> toAnswer = attempts.stream()
                .filter(a -> a.outcome().definitive())
                .map(a -> Duration.between(firstSent, a.sentAt()).plus(((HttpOutcome) a.outcome()).latency()))
                .min(Duration::compareTo)
                .filter(d -> d.compareTo(TrialResult.ANSWER_WITHIN) <= 0);
        int executions = oracle.executions(List.of(intentId())).getOrDefault(intentId(), 0);
        Operation operation = intent.operation();
        return new TrialResult(
                intentId(),
                attempts,
                executions,
                new Money(
                        drift(before, oracle.balances(), operation),
                        operation.amount().currency()),
                toAnswer,
                context.seed());
    }

    /** Σ over accounts of |actual change − expected change|, for one execution of {@code operation}. */
    static BigDecimal drift(Map<AccountRef, Money> before, Map<AccountRef, Money> after, Operation operation) {
        Currency currency = operation.amount().currency();
        BigDecimal amount = operation.amount().amount();
        Map<AccountRef, BigDecimal> expected = new HashMap<>();
        expected.merge(operation.account(), amount.negate(), BigDecimal::add);
        expected.merge(operation.counterparty().orElseThrow(), amount, BigDecimal::add);
        Set<AccountRef> accounts = new HashSet<>(expected.keySet());
        accounts.addAll(before.keySet());
        accounts.addAll(after.keySet());
        BigDecimal drift = BigDecimal.ZERO;
        for (AccountRef account : accounts) {
            Money was = before.get(account);
            Money is = after.get(account);
            Currency held = is != null ? is.currency() : was != null ? was.currency() : currency;
            BigDecimal change = amountOf(is).subtract(amountOf(was));
            if (!held.equals(currency)) {
                if (change.signum() != 0) {
                    throw new IllegalStateException("account " + account.value() + " in " + held + " moved during a "
                            + currency + " operation; drift across currencies is undefined");
                }
                continue;
            }
            drift = drift.add(change.subtract(expected.getOrDefault(account, BigDecimal.ZERO))
                    .abs());
        }
        return drift;
    }

    private static BigDecimal amountOf(Money balance) {
        return balance == null ? BigDecimal.ZERO : balance.amount();
    }

    /** Applies a rule to every trial: it passes only if every trial meets it. */
    static Control.Result judge(ScenarioId id, List<TrialResult> trials, String rule, Predicate<TrialResult> meets) {
        if (trials.isEmpty()) {
            throw new IllegalArgumentException("a control needs at least one trial");
        }
        List<TrialResult> failed = trials.stream().filter(meets.negate()).toList();
        String counted = (trials.size() - failed.size()) + "/" + trials.size() + " trials " + rule;
        if (failed.isEmpty()) {
            return new Control.Result(id, true, counted);
        }
        TrialResult first = failed.getFirst();
        return new Control.Result(
                id,
                false,
                counted + "; first exception: intent " + first.intentId().value() + ", executions "
                        + first.executions() + ", drift "
                        + first.drift().amount().toPlainString() + " "
                        + first.drift().currency().getCurrencyCode() + ", answer "
                        + first.timeToDefinitiveAnswer()
                                .map(a -> a.toMillis() + " ms")
                                .orElse("none")
                        + ", seed " + first.seed());
    }
}
