/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.scenarios;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.codeaiforge.pck.core.intent.InMemoryIntentLog;
import com.codeaiforge.pck.core.model.AttemptOutcome.HttpOutcome;
import com.codeaiforge.pck.core.model.AttemptOutcome.TimedOut;
import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.model.KeyPolicy;
import com.codeaiforge.pck.core.model.ScenarioId;
import com.codeaiforge.pck.core.scenario.TrialContext;
import com.codeaiforge.pck.core.scenario.TrialResult;
import com.codeaiforge.pck.core.scenario.Verdict;
import com.codeaiforge.pck.faults.Fault;
import com.codeaiforge.pck.faults.FaultInjector;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

class LostResponseSameKeyTest {

    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-01T12:00:00Z"), ZoneOffset.UTC);

    static List<TrialResult> run(Question scenario, InMemoryTarget target, int n) {
        var log = new InMemoryIntentLog();
        List<TrialResult> results = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            results.add(scenario.runTrial(
                    new TrialContext(target, target, target.baseUri(), log, new SplittableRandom(i), CLOCK, i, i)));
        }
        assertThat(log.all()).allMatch(intent -> intent.keyPolicy() instanceof KeyPolicy.SameKey);
        return results;
    }

    @Test
    void isFoundByItsId() {
        InMemoryTarget target = new InMemoryTarget();
        assertThat(Question.find(new ScenarioId("F1-S2")).orElseThrow().apply(target.faults()))
                .isInstanceOf(LostResponseSameKey.class);
    }

    @Test
    void holdsWhenTheRetryIsReplayed() {
        InMemoryTarget target = new InMemoryTarget();
        List<TrialResult> trials = run(new LostResponseSameKey(target.faults()), target, 3);

        TrialResult first = trials.getFirst();
        assertThat(first.attempts()).hasSize(2);
        assertThat(first.attempts().get(0).outcome()).isInstanceOf(TimedOut.class);
        assertThat(first.attempts().get(1).outcome()).isEqualTo(new HttpOutcome(201, Duration.ZERO));
        assertThat(first.executions()).isEqualTo(1);
        assertThat(first.drift().amount()).isZero();
        assertThat(first.timeToDefinitiveAnswer()).contains(Duration.ZERO);
        assertThat(new LostResponseSameKey(target.faults()).judge(trials))
                .isEqualTo(new Verdict.Holds("3/3 trials executed at most once with a definitive answer"));
    }

    @Test
    void seededDefectIsRefutedWhenTheRetryExecutesAgain() {
        InMemoryTarget target = new InMemoryTarget().ignoreKeys();
        List<TrialResult> trials = run(new LostResponseSameKey(target.faults()), target, 2);

        assertThat(trials).allSatisfy(t -> assertThat(t.executions()).isEqualTo(2));
        assertThat(new LostResponseSameKey(target.faults()).judge(trials))
                .isInstanceOfSatisfying(
                        Verdict.Refuted.class,
                        r -> assertThat(r.summary())
                                .startsWith(
                                        "0/2 trials executed at most once with a definitive answer; first exception: ")
                                .contains("executions 2, drift 2.00 EUR, answer 0 ms"));
    }

    @Test
    void isRefutedWhenNoRetryGetsADefinitiveAnswerAndStopsAtFiveAttempts() {
        InMemoryTarget target = new InMemoryTarget().respondWith(425);
        List<TrialResult> trials = run(new LostResponseSameKey(target.faults()), target, 1);

        TrialResult only = trials.getFirst();
        assertThat(only.attempts()).hasSize(Trial.MAX_ATTEMPTS);
        assertThat(only.executions()).isEqualTo(1);
        assertThat(only.timeToDefinitiveAnswer()).isEmpty();
        assertThat(new LostResponseSameKey(target.faults()).judge(trials))
                .isInstanceOfSatisfying(
                        Verdict.Refuted.class, r -> assertThat(r.summary()).contains("answer none"));
    }

    @Test
    void aTrialWhoseCommitIsNeverObservedStopsTheRun() {
        InMemoryTarget target = new InMemoryTarget();
        FaultInjector neverTriggered = new FaultInjector() {
            @Override
            public void arm(Fault fault, IntentId intent) {}

            @Override
            public boolean awaitTriggered(Duration timeout) {
                return false;
            }

            @Override
            public void disarm() {}
        };
        assertThatIllegalStateException()
                .isThrownBy(() -> run(new LostResponseSameKey(neverTriggered), target, 1))
                .withMessageContaining("cannot test a response lost after commit");
    }
}
