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
import com.codeaiforge.pck.core.scenario.TrialContext;
import com.codeaiforge.pck.core.scenario.TrialResult;
import com.codeaiforge.pck.core.target.Batch;
import com.codeaiforge.pck.core.target.CrashPoint;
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
import java.util.function.IntFunction;

/**
 * One trial's bookkeeping, shared by every scenario: the intent is logged before anything is sent (invariant 2),
 * attempts go only through the {@link AttemptGate}, and executions and drift come only from the ledger (invariant 1).
 *
 * <p>Drift is the sum over every account of |actual change − expected change| in the operation's currency, where the
 * expected change is one execution of the logged intent ({@link #expectedChanges}): zero when it executed exactly once,
 * twice the amount for each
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
    // The intent attempts are sent for: the trial's own, or a second one that reuses its key (F1-S4).
    private Intent current;
    private final LedgerOracle oracle;
    private final Map<AccountRef, Money> before;
    private final AttemptGate gate;
    private final List<Attempt> attempts = new ArrayList<>();

    private Trial(TrialContext context, Intent intent, LedgerOracle oracle, Map<AccountRef, Money> before) {
        this.context = context;
        this.intent = intent;
        this.current = intent;
        this.oracle = oracle;
        this.before = before;
        this.gate = new AttemptGate(context.intentLog(), context.clock());
    }

    /** Draws the intent id from the trial's seed, reads every balance, then logs the intent. */
    static Trial begin(TrialContext context, Function<IntentId, KeyPolicy> keyPolicy) {
        IntentId id = IntentId.random(context.random());
        Operation operation = context.adapter().operation(context.target(), id);
        expectedChanges(operation); // refuses a kind whose expected change is not defined, before anything is logged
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

    Operation operation() {
        return intent.operation();
    }

    /**
     * From now on, attempts are sent for {@code second}, which reuses this trial's key with another payload. It is
     * logged before anything is sent for it (invariant 2). The trial's result stays the first intent's: its executions
     * count both intents, and its drift expects the first intent alone to execute.
     *
     * @throws IllegalStateException if the trial's intent has no key to reuse
     */
    void reuseKey(Operation second) {
        if (!(intent.keyPolicy() instanceof KeyPolicy.SameKey key)) {
            throw new IllegalStateException("only a keyed intent's key can be reused: " + intent.keyPolicy());
        }
        current = new Intent(
                second,
                new KeyPolicy.ReusedKeyDifferentPayload(key.key(), intentId()),
                context.clock().instant());
        context.intentLog().record(current);
    }

    /** Sends the next attempt for the current intent to the context's endpoint. */
    Attempt send(Duration timeout) {
        Attempt attempt = permit(attemptsOfCurrent() + 1, timeout);
        attempts.add(attempt);
        return attempt;
    }

    private int attemptsOfCurrent() {
        return (int) attempts.stream()
                .filter(a -> a.intentId().equals(current.intentId()))
                .count();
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
     * Sends the first attempt inside the target's crash window: once the target claims it, the claiming process is
     * killed and restarted before the outcome (ADR-0018). The attempt runs on its own thread, since it waits on the
     * held target while this one watches for the claim.
     *
     * @return whether the claim was observed within {@link #COMMIT_TIMEOUT}; if not, nothing was killed
     */
    boolean sendWithCrash(CrashPoint crash) {
        boolean claimed;
        Future<Attempt> attempt;
        try (ExecutorService thread = Executors.newVirtualThreadPerTaskExecutor()) {
            int number = attemptsOfCurrent() + 1;
            try (CrashPoint.Hold hold = crash.hold(current.operation())) {
                attempt = thread.submit(() -> permit(number, CLIENT_TIMEOUT));
                claimed = hold.awaitClaim(COMMIT_TIMEOUT);
                if (claimed) {
                    hold.killClaimant();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted while waiting for the claim", e);
            }
        }
        attempts.add(sent(attempt));
        return claimed;
    }

    /**
     * Retries until the last attempt was answered definitively or {@link #MAX_ATTEMPTS} were sent. Before each retry
     * the client backs off exponentially with full jitter, the jitter drawn from the trial's seeded random so a seed
     * reproduces its waits.
     */
    void retryUntilDefinitive() {
        while (attemptsOfCurrent() < MAX_ATTEMPTS
                && !attempts.getLast().outcome().definitive()) {
            long bound = BACKOFF_BASE.toMillis() << (attemptsOfCurrent() - 1);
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
        return sendConcurrently(n, number -> permit(number, timeout));
    }

    /**
     * Sends {@code n} batches at once, each holding the current intent as its only request, as {@link
     * #sendConcurrently(int, Duration)} sends attempts.
     */
    List<Attempt> sendBatchesConcurrently(Batch batch, int n) {
        Intent batched = current;
        return sendConcurrently(
                n,
                number -> gate.permit(
                        batched.intentId(),
                        number,
                        () -> batch.send(
                                context.endpoint(), batched.operation(), batched.keyPolicy(), CLIENT_TIMEOUT)));
    }

    private List<Attempt> sendConcurrently(int n, IntFunction<Attempt> permit) {
        int first = attempts.size() + 1;
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Attempt>> sending = new ArrayList<>(n);
        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < n; i++) {
                int number = first + i;
                sending.add(threads.submit(() -> {
                    start.await();
                    return permit.apply(number);
                }));
            }
            start.countDown();
        }
        List<Attempt> sent = sending.stream().map(Trial::sent).toList();
        attempts.addAll(sent);
        return sent;
    }

    private Attempt permit(int number, Duration timeout) {
        Intent sending = current;
        return gate.permit(
                sending.intentId(),
                number,
                () -> context.adapter()
                        .send(context.target(), context.endpoint(), sending.operation(), sending.keyPolicy(), timeout));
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

    /** @return how many times the ledger shows the trial's intent executed so far */
    int executionsSoFar() {
        return oracle.executions(List.of(intentId())).getOrDefault(intentId(), 0);
    }

    /** Asks the ledger what happened. */
    TrialResult end() {
        // The time to a definitive answer is the trial's own intent's.
        List<Attempt> own =
                attempts.stream().filter(a -> a.intentId().equals(intentId())).toList();
        Instant firstSent =
                own.stream().map(Attempt::sentAt).min(Instant::compareTo).orElseThrow();
        Optional<Duration> toAnswer = own.stream()
                .filter(a -> a.outcome().definitive())
                .map(a -> Duration.between(firstSent, a.sentAt()).plus(((HttpOutcome) a.outcome()).latency()))
                .min(Duration::compareTo)
                .filter(d -> d.compareTo(TrialResult.ANSWER_WITHIN) <= 0);
        List<IntentId> ids = current == intent ? List.of(intentId()) : List.of(intentId(), current.intentId());
        int executions = oracle.executions(ids).values().stream()
                .mapToInt(Integer::intValue)
                .sum();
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

    /**
     * How one execution of {@code operation} moves each balance, as the target's balances read them: a transfer debits
     * its account and credits its counterparty; a deposit credits its account; a repayment lowers its loan's
     * outstanding balance.
     */
    static Map<AccountRef, BigDecimal> expectedChanges(Operation operation) {
        BigDecimal amount = operation.amount().amount();
        Map<AccountRef, BigDecimal> expected = new HashMap<>();
        switch (operation.kind()) {
            case TRANSFER -> {
                expected.merge(operation.account(), amount.negate(), BigDecimal::add);
                expected.merge(operation.counterparty().orElseThrow(), amount, BigDecimal::add);
            }
            case DEPOSIT -> expected.put(operation.account(), amount);
            case REPAYMENT -> expected.put(operation.account(), amount.negate());
            // ponytail: no target sends these yet; define them with the first adapter that does.
            case WITHDRAWAL, PAYMENT ->
                throw new IllegalStateException("no expected balance change defined for " + operation.kind());
        }
        return expected;
    }

    /** Σ over accounts of |actual change − expected change|, for one execution of {@code operation}. */
    static BigDecimal drift(Map<AccountRef, Money> before, Map<AccountRef, Money> after, Operation operation) {
        Currency currency = operation.amount().currency();
        BigDecimal amount = operation.amount().amount();
        Map<AccountRef, BigDecimal> expected = expectedChanges(operation);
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
}
