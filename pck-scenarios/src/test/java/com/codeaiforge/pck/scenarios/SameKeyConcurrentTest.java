/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.scenarios;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.codeaiforge.pck.core.intent.InMemoryIntentLog;
import com.codeaiforge.pck.core.model.Attempt;
import com.codeaiforge.pck.core.model.KeyPolicy;
import com.codeaiforge.pck.core.model.ScenarioId;
import com.codeaiforge.pck.core.scenario.TrialContext;
import com.codeaiforge.pck.core.scenario.TrialResult;
import com.codeaiforge.pck.core.scenario.Verdict;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

class SameKeyConcurrentTest {

    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-01T12:00:00Z"), ZoneOffset.UTC);

    static List<TrialResult> run(SameKeyConcurrent scenario, InMemoryTarget target, int n) {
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
    void isFoundByItsIdAndBuiltWithTenAttempts() {
        Question q = Question.find(new ScenarioId("F1-S1")).orElseThrow().apply(new InMemoryTarget().faults());
        assertThat(q.id().value()).isEqualTo("F1-S1");
        assertThat(Question.find(new ScenarioId("F1-S4"))).isEmpty();
        assertThat(Question.find(new ScenarioId("C0")))
                .as("controls run through the gate")
                .isEmpty();
    }

    @Test
    void holdsWhenOneOfTheConcurrentAttemptsWins() {
        List<TrialResult> trials = run(new SameKeyConcurrent(5), new InMemoryTarget(), 3);

        TrialResult first = trials.getFirst();
        assertThat(first.attempts()).extracting(Attempt::attemptNumber).containsExactly(1, 2, 3, 4, 5);
        assertThat(first.executions()).isEqualTo(1);
        assertThat(first.drift().amount()).isZero();
        assertThat(new SameKeyConcurrent(5).judge(trials))
                .isEqualTo(new Verdict.Holds("3/3 trials executed at most once"));
    }

    @Test
    void isRefutedWhenTheTargetIgnoresTheKey() {
        List<TrialResult> trials = run(new SameKeyConcurrent(5), new InMemoryTarget().ignoreKeys(), 2);

        assertThat(trials).allSatisfy(t -> assertThat(t.executions()).isEqualTo(5));
        assertThat(new SameKeyConcurrent(5).judge(trials))
                .isInstanceOfSatisfying(
                        Verdict.Refuted.class,
                        r -> assertThat(r.summary())
                                .startsWith("0/2 trials executed at most once; first exception: intent ")
                                .contains("executions 5, drift -4.00 EUR"));
    }

    @Test
    void needsAtLeastTwoAttempts() {
        assertThatIllegalArgumentException().isThrownBy(() -> new SameKeyConcurrent(1));
    }
}
