/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.scenarios;

import static org.assertj.core.api.Assertions.assertThat;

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

class SameKeyConcurrentBatchesTest {

    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-02T12:00:00Z"), ZoneOffset.UTC);

    static List<TrialResult> run(InMemoryTarget target, int n) {
        var log = new InMemoryIntentLog();
        List<TrialResult> results = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            results.add(new SameKeyConcurrentBatches()
                    .runTrial(new TrialContext(
                            target, target, target.baseUri(), log, new SplittableRandom(i), CLOCK, i, i)));
        }
        return results;
    }

    @Test
    void isFoundByItsIdAndNeedsABatch() {
        InMemoryTarget target = new InMemoryTarget();
        Question q = Question.find(new ScenarioId("F1-S7")).orElseThrow().apply(target.faults());
        assertThat(q).isInstanceOf(SameKeyConcurrentBatches.class);
        assertThat(q.unsupportedOn(target, target)).isEmpty();
        InMemoryTarget noBatch = new InMemoryTarget().withoutBatch();
        assertThat(q.unsupportedOn(noBatch, noBatch))
                .contains("in-memory has no batch in one enclosing transaction: F1-S7 cannot run on it");
    }

    @Test
    void holdsWhenOneBatchCommitsAndTheOtherRollsBack() {
        List<TrialResult> trials = run(new InMemoryTarget(), 2);

        assertThat(trials).allSatisfy(t -> {
            assertThat(t.attempts()).hasSize(SameKeyConcurrentBatches.BATCHES);
            assertThat(t.executions()).isEqualTo(1);
        });
        SameKeyConcurrentBatches q = new SameKeyConcurrentBatches();
        assertThat(q.judge(trials))
                .isEqualTo(new Verdict.Holds("2/2 trials executed exactly once; batches answered 201 ×2 409 ×2"));
    }

    @Test
    void isRefutedWhenBothBatchesCommit() {
        List<TrialResult> trials = run(new InMemoryTarget().ignoreKeys(), 2);

        assertThat(trials).allSatisfy(t -> assertThat(t.executions()).isEqualTo(2));
        assertThat(new SameKeyConcurrentBatches().judge(trials))
                .isInstanceOfSatisfying(
                        Verdict.Refuted.class,
                        r -> assertThat(r.summary())
                                .startsWith(
                                        "0/2 trials executed exactly once; batches answered 201 ×4; first exception: "));
    }
}
