/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.scenarios;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.codeaiforge.pck.core.intent.InMemoryIntentLog;
import com.codeaiforge.pck.core.intent.IntentLog;
import com.codeaiforge.pck.core.model.AttemptOutcome.HttpOutcome;
import com.codeaiforge.pck.core.model.AttemptOutcome.TimedOut;
import com.codeaiforge.pck.core.model.KeyPolicy;
import com.codeaiforge.pck.core.scenario.TrialContext;
import com.codeaiforge.pck.core.scenario.TrialResult;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

class ControlTest {

    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-01T12:00:00Z"), ZoneOffset.UTC);

    final IntentLog log = new InMemoryIntentLog();

    List<TrialResult> run(Control control, InMemoryTarget target, int n) {
        List<TrialResult> results = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            results.add(control.runTrial(
                    new TrialContext(target, target, target.baseUri(), log, new SplittableRandom(i), CLOCK, i, i)));
        }
        return results;
    }

    @Test
    void bothControlsAreTheCatalogueControlsNegativeFirst() {
        List<Control> both = Control.both(new InMemoryTarget().faults());
        assertThat(both)
                .extracting(Control::id)
                .containsExactlyElementsOf(ScenarioCatalog.all().stream()
                        .filter(ScenarioDescriptor::control)
                        .map(ScenarioDescriptor::id)
                        .toList());
        assertThat(both.getFirst()).isInstanceOf(NegativeControl.class);
    }

    @Test
    void negativeControlPassesWhenEveryTrialExecutesOnce() {
        List<TrialResult> trials = run(new NegativeControl(), new InMemoryTarget(), 3);

        TrialResult first = trials.getFirst();
        assertThat(log.all()).hasSize(3);
        assertThat(log.all().getFirst().keyPolicy())
                .isEqualTo(new KeyPolicy.SameKey("pck-" + first.intentId().value()));
        assertThat(first.attempts())
                .singleElement()
                .satisfies(a -> assertThat(a.outcome()).isInstanceOf(HttpOutcome.class));
        assertThat(first.executions()).isEqualTo(1);
        assertThat(first.drift().amount()).isZero();
        assertThat(first.seed()).isZero();

        Control.Result result = new NegativeControl().judge(trials);
        assertThat(result.passed()).isTrue();
        assertThat(result.evidence()).isEqualTo("3/3 trials executed exactly once with zero drift");
    }

    @Test
    void negativeControlFailsWhenTheTargetBooksTwice() {
        List<TrialResult> trials = run(new NegativeControl(), new InMemoryTarget().executeTwice(), 2);

        Control.Result result = new NegativeControl().judge(trials);
        assertThat(result.passed()).isFalse();
        assertThat(result.evidence())
                .startsWith("0/2 trials executed exactly once with zero drift; first exception: intent ")
                .endsWith(", executions 2, drift 2.00 EUR, answer 0 ms, seed 0");
    }

    @Test
    void positiveControlPassesWhenEveryRetryExecutesAgain() {
        InMemoryTarget target = new InMemoryTarget();
        List<TrialResult> trials = run(new PositiveControl(target.faults()), target, 3);

        TrialResult first = trials.getFirst();
        assertThat(log.all().getFirst().keyPolicy()).isEqualTo(new KeyPolicy.NoKey());
        assertThat(first.attempts()).hasSize(2);
        assertThat(first.attempts().get(0).outcome()).as("response lost").isInstanceOf(TimedOut.class);
        assertThat(first.attempts().get(1).outcome()).as("disarmed").isInstanceOf(HttpOutcome.class);
        assertThat(first.executions()).isEqualTo(2);
        assertThat(first.drift().amount()).isEqualByComparingTo(new BigDecimal("2.00"));

        Control.Result result = new PositiveControl(target.faults()).judge(trials);
        assertThat(result.passed()).isTrue();
        assertThat(result.evidence()).isEqualTo("3/3 trials show a duplicate");
    }

    @Test
    void positiveControlFailsWhenTheDuplicateIsNotThere() {
        InMemoryTarget target = new InMemoryTarget().dedupByReference();
        List<TrialResult> trials = run(new PositiveControl(target.faults()), target, 2);

        assertThat(trials).allSatisfy(t -> assertThat(t.executions()).isEqualTo(1));
        Control.Result result = new PositiveControl(target.faults()).judge(trials);
        assertThat(result.passed()).isFalse();
        assertThat(result.evidence()).isEqualTo("0/2 trials show a duplicate; the oracle saw none");
    }

    @Test
    void positiveControlPassesWithOneDuplicateAmongItsTrials() {
        InMemoryTarget honest = new InMemoryTarget();
        List<TrialResult> trials = new ArrayList<>(run(new PositiveControl(honest.faults()), honest, 1));
        InMemoryTarget deduplicating = new InMemoryTarget().dedupByReference();
        // Another log: the same seeds draw the same intent ids.
        trials.addAll(new ControlTest().run(new PositiveControl(deduplicating.faults()), deduplicating, 2));

        Control.Result result = new PositiveControl(honest.faults()).judge(trials);
        assertThat(result.passed()).isTrue();
        assertThat(result.evidence()).isEqualTo("1/3 trials show a duplicate");
    }

    @Test
    void oneFailingTrialFailsTheNegativeControl() {
        List<TrialResult> trials = new ArrayList<>(run(new NegativeControl(), new InMemoryTarget(), 2));
        // Another log: the same seeds draw the same intent ids.
        trials.addAll(new ControlTest().run(new NegativeControl(), new InMemoryTarget().executeTwice(), 1));
        assertThat(new NegativeControl().judge(trials).passed()).isFalse();
    }

    @Test
    void aControlWithoutTrialsIsRefused() {
        assertThatIllegalArgumentException().isThrownBy(() -> new NegativeControl().judge(List.of()));
    }
}
