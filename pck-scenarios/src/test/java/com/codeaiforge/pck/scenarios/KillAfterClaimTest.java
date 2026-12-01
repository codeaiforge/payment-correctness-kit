/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.scenarios;

import static org.assertj.core.api.Assertions.assertThat;

import com.codeaiforge.pck.core.intent.InMemoryIntentLog;
import com.codeaiforge.pck.core.model.AttemptOutcome.ConnectionFailed;
import com.codeaiforge.pck.core.model.AttemptOutcome.HttpOutcome;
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

class KillAfterClaimTest {

    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-01T12:00:00Z"), ZoneOffset.UTC);

    static List<TrialResult> run(InMemoryTarget target, int n) {
        var log = new InMemoryIntentLog();
        List<TrialResult> results = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            results.add(new KillAfterClaim()
                    .runTrial(new TrialContext(
                            target, target, target.baseUri(), log, new SplittableRandom(i), CLOCK, i, i)));
        }
        return results;
    }

    @Test
    void isFoundByItsIdAndNeedsACrashPoint() {
        InMemoryTarget target = new InMemoryTarget();
        Question q = Question.find(new ScenarioId("F1-S6")).orElseThrow().apply(target.faults());
        assertThat(q).isInstanceOf(KillAfterClaim.class);
        assertThat(q.unsupportedOn(target, target)).isEmpty();
        assertThat(new SameKeyConcurrent(2).unsupportedOn(target, target)).isEmpty();
    }

    @Test
    void holdsWhenTheKilledClaimIsReleasedAndTheRetryExecutesOnce() {
        List<TrialResult> trials = run(new InMemoryTarget(), 2);

        TrialResult first = trials.getFirst();
        assertThat(first.attempts().get(0).outcome()).as("killed").isInstanceOf(ConnectionFailed.class);
        assertThat(first.attempts().get(1).outcome()).isEqualTo(new HttpOutcome(201, java.time.Duration.ZERO));
        assertThat(first.executions()).isEqualTo(1);
        assertThat(first.timeToDefinitiveAnswer()).isPresent();
        assertThat(new KillAfterClaim().judge(trials))
                .isEqualTo(
                        new Verdict.Holds("2/2 trials executed at most once, none missed, with a definitive answer"));
    }

    @Test
    void isRefutedWhenAKilledClaimIsNeverReleased() {
        List<TrialResult> trials = run(new InMemoryTarget().stuckClaims(), 1);

        TrialResult only = trials.getFirst();
        assertThat(only.attempts()).hasSize(Trial.MAX_ATTEMPTS);
        assertThat(only.attempts().subList(1, Trial.MAX_ATTEMPTS))
                .allSatisfy(
                        a -> assertThat(((HttpOutcome) a.outcome()).status()).isEqualTo(425));
        assertThat(only.executions()).isZero();
        assertThat(new KillAfterClaim().judge(trials))
                .isInstanceOfSatisfying(
                        Verdict.Refuted.class,
                        r -> assertThat(r.summary()).contains("executions 0, drift 2.00 EUR, answer none"));
    }
}
