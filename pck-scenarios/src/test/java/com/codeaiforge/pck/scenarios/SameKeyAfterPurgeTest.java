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

class SameKeyAfterPurgeTest {

    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-01T12:00:00Z"), ZoneOffset.UTC);

    static List<TrialResult> run(InMemoryTarget target, int n) {
        var log = new InMemoryIntentLog();
        List<TrialResult> results = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            results.add(new SameKeyAfterPurge()
                    .runTrial(new TrialContext(
                            target, target, target.baseUri(), log, new SplittableRandom(i), CLOCK, i, i)));
        }
        return results;
    }

    @Test
    void isFoundByItsIdAndNeedsAKeyPurge() {
        InMemoryTarget target = new InMemoryTarget();
        Question q = Question.find(new ScenarioId("F1-S5")).orElseThrow().apply(target.faults());
        assertThat(q).isInstanceOf(SameKeyAfterPurge.class);
        assertThat(q.unsupportedOn(target, target)).isEmpty();
        InMemoryTarget noPurge = new InMemoryTarget().withoutKeyPurge();
        assertThat(q.unsupportedOn(noPurge, noPurge))
                .contains("in-memory has no purge of processed keys: F1-S5 cannot run on it");
    }

    @Test
    void isRefutedWhenTheLateRetryExecutesAgain() {
        List<TrialResult> trials = run(new InMemoryTarget(), 2);

        assertThat(trials.getFirst().attempts()).hasSize(2);
        assertThat(trials).allSatisfy(t -> assertThat(t.executions()).isEqualTo(2));
        assertThat(new SameKeyAfterPurge().judge(trials))
                .isInstanceOfSatisfying(
                        Verdict.Refuted.class,
                        r -> assertThat(r.summary()).startsWith("0/2 trials executed at most once; first exception: "));
    }

    @Test
    void holdsWhenTheTargetStillRecognisesThePurgedKey() {
        List<TrialResult> trials = run(new InMemoryTarget().keepKeysOnPurge(), 2);

        assertThat(trials).allSatisfy(t -> assertThat(t.executions()).isEqualTo(1));
        assertThat(new SameKeyAfterPurge().judge(trials))
                .isEqualTo(new Verdict.Holds("2/2 trials executed at most once"));
    }

    @Test
    void aKeyThatIsNotPurgedStopsTheRun() {
        InMemoryTarget stubborn = new InMemoryTarget().purgeFails();
        assertThatIllegalStateException().isThrownBy(() -> run(stubborn, 1)).withMessageContaining("was not purged");
    }
}
