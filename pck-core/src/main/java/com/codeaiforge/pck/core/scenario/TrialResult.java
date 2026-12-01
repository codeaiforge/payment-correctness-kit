/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.scenario;

import com.codeaiforge.pck.core.model.Attempt;
import com.codeaiforge.pck.core.model.AttemptOutcome.HttpOutcome;
import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.model.Money;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * The result of one trial. {@code executions} comes from the ledger, never from the attempts' outcomes.
 *
 * @param intentId the trial's intent
 * @param attempts the attempts sent, in order
 * @param executions how many times the ledger shows the intent executed
 * @param drift ledger balance difference from what the intent log implies
 * @param timeToDefinitiveAnswer from the first attempt until the first {@linkplain
 *     com.codeaiforge.pck.core.model.AttemptOutcome#definitive() definitive} response arrived; empty if none arrived
 *     within {@link #ANSWER_WITHIN}
 * @param seed the trial's seed
 */
public record TrialResult(
        IntentId intentId,
        List<Attempt> attempts,
        int executions,
        Money drift,
        Optional<Duration> timeToDefinitiveAnswer,
        long seed) {

    /** How long the client waits at most for a definitive answer, counted from its first attempt. */
    public static final Duration ANSWER_WITHIN = Duration.ofSeconds(60);

    public TrialResult {
        if (intentId == null || attempts == null || drift == null || timeToDefinitiveAnswer == null) {
            throw new IllegalArgumentException("trial result fields must not be null");
        }
        timeToDefinitiveAnswer.ifPresent(d -> {
            if (d.isNegative() || d.compareTo(ANSWER_WITHIN) > 0) {
                throw new IllegalArgumentException(
                        "time to a definitive answer outside 0.." + ANSWER_WITHIN + ": " + d);
            }
        });
        if (executions < 0) {
            throw new IllegalArgumentException("executions must be >= 0: " + executions);
        }
        attempts = List.copyOf(attempts);
    }

    /** @return whether the ledger shows more than one execution */
    public boolean duplicate() {
        return executions > 1;
    }

    /** @return whether the ledger shows no execution although an attempt was answered 2xx */
    public boolean missed() {
        return executions == 0
                && attempts.stream().anyMatch(a -> a.outcome() instanceof HttpOutcome h && h.successful());
    }
}
