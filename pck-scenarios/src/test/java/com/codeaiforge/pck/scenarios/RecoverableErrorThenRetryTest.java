/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.scenarios;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.codeaiforge.pck.core.intent.InMemoryIntentLog;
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

class RecoverableErrorThenRetryTest {

    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-02T12:00:00Z"), ZoneOffset.UTC);

    static List<TrialResult> run(InMemoryTarget target, int n) {
        var log = new InMemoryIntentLog();
        List<TrialResult> results = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            results.add(new RecoverableErrorThenRetry()
                    .runTrial(new TrialContext(
                            target, target, target.baseUri(), log, new SplittableRandom(i), CLOCK, i, i)));
        }
        return results;
    }

    @Test
    void isFoundByItsIdAndNeedsARecoverableFailure() {
        InMemoryTarget target = new InMemoryTarget();
        Question q = Question.find(new ScenarioId("F1-S8")).orElseThrow().apply(target.faults());
        assertThat(q).isInstanceOf(RecoverableErrorThenRetry.class);
        assertThat(q.unsupportedOn(target, target)).isEmpty();
        InMemoryTarget none = new InMemoryTarget().withoutRecoverableFailure();
        assertThat(q.unsupportedOn(none, none))
                .contains("in-memory cannot make an operation fail recoverably: F1-S8 cannot run on it");
    }

    @Test
    void holdsWhenTheKeyIsReleasedAndTheRetryExecutesOnce() {
        List<TrialResult> trials = run(new InMemoryTarget(), 2);

        assertThat(trials).allSatisfy(t -> {
            assertThat(t.attempts()).hasSize(2);
            assertThat(t.executions()).isEqualTo(1);
        });
        assertThat(new RecoverableErrorThenRetry().judge(trials))
                .isEqualTo(
                        new Verdict.Holds("2/2 trials executed exactly once after the retry; answered 201 ×2 403 ×2"));
    }

    @Test
    void isRefutedWhenTheKeyIsKeptAndTheRetryReplaysTheFailure() {
        List<TrialResult> trials = run(new InMemoryTarget().keepKeyOnRecoverableError(), 2);

        assertThat(trials).allSatisfy(t -> assertThat(t.executions()).isZero());
        assertThat(new RecoverableErrorThenRetry().judge(trials))
                .isInstanceOfSatisfying(
                        Verdict.Refuted.class,
                        r -> assertThat(r.summary()).startsWith("0/2 trials executed exactly once after the retry"));
    }

    @Test
    void aFirstAttemptThatExecutedStopsTheRun() {
        InMemoryTarget target = new InMemoryTarget().failureDoesNotFail();
        assertThatIllegalStateException()
                .isThrownBy(() -> run(target, 1))
                .withMessageContaining("executed on its armed first attempt");
    }
}
