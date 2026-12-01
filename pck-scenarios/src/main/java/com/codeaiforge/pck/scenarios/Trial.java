/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.scenarios;

import com.codeaiforge.pck.core.intent.AttemptGate;
import com.codeaiforge.pck.core.model.Attempt;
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
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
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
 * <p>Drift is how far the operation's account moved beyond the one execution the intent log implies: zero when the
 * operation executed exactly once, minus the amount for each duplicate of a transfer, plus the amount if it never
 * executed. Trials run one at a time, so no other operation moves the account in between.
 */
final class Trial {

    private final TrialContext context;
    private final Intent intent;
    private final LedgerOracle oracle;
    private final Money before;
    private final AttemptGate gate;
    private final List<Attempt> attempts = new ArrayList<>();

    private Trial(TrialContext context, Intent intent, LedgerOracle oracle, Money before) {
        this.context = context;
        this.intent = intent;
        this.oracle = oracle;
        this.before = before;
        this.gate = new AttemptGate(context.intentLog(), context.clock());
    }

    /** Draws the intent id from the trial's seed, reads the account's balance, then logs the intent. */
    static Trial begin(TrialContext context, Function<IntentId, KeyPolicy> keyPolicy) {
        IntentId id = IntentId.random(context.random());
        Operation operation = context.adapter().operation(context.target(), id);
        if (operation.kind() != OperationKind.TRANSFER) {
            // ponytail: drift's sign is defined for transfers only; other kinds arrive with the Fineract adapter (M2).
            throw new IllegalStateException("only TRANSFER operations are supported yet: " + operation.kind());
        }
        LedgerOracle oracle = context.adapter().oracle(context.target());
        Money before = balance(oracle, operation);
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
        Duration toAnswer = Duration.between(firstSent, context.clock().instant());
        int executions = oracle.executions(List.of(intentId())).getOrDefault(intentId(), 0);
        Money after = balance(oracle, intent.operation());
        BigDecimal expectedChange = intent.operation().amount().amount().negate();
        BigDecimal drift = after.amount().subtract(before.amount()).subtract(expectedChange);
        return new TrialResult(
                intentId(),
                attempts,
                executions,
                new Money(drift, before.currency()),
                toAnswer.isNegative() ? Duration.ZERO : toAnswer,
                context.seed());
    }

    private static Money balance(LedgerOracle oracle, Operation operation) {
        Money zero = new Money(BigDecimal.ZERO, operation.amount().currency());
        Money balance = oracle.balances().getOrDefault(operation.account(), zero);
        if (!balance.currency().equals(zero.currency())) {
            throw new IllegalStateException("account " + operation.account().value() + " is in " + balance.currency()
                    + ", the operation in " + zero.currency());
        }
        return balance;
    }

    /** Applies a control's rule to every trial: it passes only if every trial meets it. */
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
                        + first.drift().currency().getCurrencyCode() + ", seed " + first.seed());
    }
}
