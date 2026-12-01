/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.scenarios;

import static org.assertj.core.api.Assertions.assertThat;

import com.codeaiforge.pck.core.intent.InMemoryIntentLog;
import com.codeaiforge.pck.core.model.Attempt;
import com.codeaiforge.pck.core.model.AttemptOutcome;
import com.codeaiforge.pck.core.model.AttemptOutcome.HttpOutcome;
import com.codeaiforge.pck.core.model.Intent;
import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.model.KeyPolicy;
import com.codeaiforge.pck.core.model.Money;
import com.codeaiforge.pck.core.model.ScenarioId;
import com.codeaiforge.pck.core.scenario.TrialContext;
import com.codeaiforge.pck.core.scenario.TrialResult;
import com.codeaiforge.pck.core.scenario.Verdict;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.SplittableRandom;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SameKeyDifferentPayloadTest {

    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-01T12:00:00Z"), ZoneOffset.UTC);

    final InMemoryIntentLog log = new InMemoryIntentLog();

    List<TrialResult> run(InMemoryTarget target, int n) {
        List<TrialResult> results = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            results.add(new SameKeyDifferentPayload()
                    .runTrial(new TrialContext(
                            target, target, target.baseUri(), log, new SplittableRandom(i), CLOCK, i, i)));
        }
        return results;
    }

    @Test
    void isFoundByItsId() {
        assertThat(Question.find(new ScenarioId("F1-S4")).orElseThrow().apply(new InMemoryTarget().faults()))
                .isInstanceOf(SameKeyDifferentPayload.class);
    }

    @Test
    void holdsWhenTheReusedKeyIsReplayedAndBothIntentsAreLoggedFirst() {
        List<TrialResult> trials = run(new InMemoryTarget(), 2);

        TrialResult first = trials.getFirst();
        List<Intent> intents = log.all();
        assertThat(intents).hasSize(4);
        Intent original = intents.get(0);
        Intent reuse = intents.get(1);
        assertThat(original.intentId()).isEqualTo(first.intentId());
        assertThat(reuse.keyPolicy())
                .isEqualTo(new KeyPolicy.ReusedKeyDifferentPayload(
                        "pck-" + first.intentId().value(), first.intentId()));
        assertThat(reuse.operation().account()).isEqualTo(original.operation().account());
        assertThat(reuse.operation().amount().amount()).isEqualByComparingTo("2.00");

        assertThat(first.attempts())
                .extracting(Attempt::intentId)
                .containsExactly(original.intentId(), reuse.intentId());
        assertThat(first.executions()).isEqualTo(1);
        assertThat(first.drift().amount()).isZero();
        assertThat(new SameKeyDifferentPayload().judge(trials))
                .isEqualTo(new Verdict.Holds("2/2 trials executed the key once;"
                        + " second request: 0 rejected (4xx), 2 answered 2xx, 0 other"));
    }

    @Test
    void isRefutedWhenTheSecondPayloadExecutes() {
        List<TrialResult> trials = run(new InMemoryTarget().ignoreKeys(), 1);

        assertThat(trials.getFirst().executions()).isEqualTo(2);
        assertThat(trials.getFirst().drift().amount())
                .as("2.00 moved that the log never meant")
                .isEqualByComparingTo("4.00");
        assertThat(new SameKeyDifferentPayload().judge(trials))
                .isInstanceOfSatisfying(
                        Verdict.Refuted.class,
                        r -> assertThat(r.summary())
                                .startsWith(
                                        "0/1 trials executed the key once; second request: 0 rejected (4xx), 1 answered 2xx"));
    }

    @Test
    void theSecondRequestIsFoundAfterTheFirstDefinitiveAnswerOrAfterFiveAttempts() {
        IntentId id = new IntentId(new UUID(0x4000L, 9));
        Money zero = new Money(new BigDecimal("0.00"), Currency.getInstance("EUR"));
        List<TrialResult> trials = List.of(
                result(id, zero, timeout(), status(201), status(409)),
                result(id, zero, status(200), status(422)),
                result(id, zero, timeout(), timeout(), timeout(), timeout(), timeout(), status(503)));
        assertThat(Rule.secondRequestAnswers(trials))
                .isEqualTo("second request: 2 rejected (4xx), 0 answered 2xx, 1 other");
    }

    static AttemptOutcome timeout() {
        return new AttemptOutcome.TimedOut(Duration.ofSeconds(5));
    }

    static AttemptOutcome status(int s) {
        return new HttpOutcome(s, Duration.ZERO);
    }

    static TrialResult result(IntentId id, Money drift, AttemptOutcome... outcomes) {
        List<Attempt> attempts = new ArrayList<>();
        for (int i = 0; i < outcomes.length; i++) {
            attempts.add(new Attempt(id, i + 1, Instant.EPOCH, outcomes[i]));
        }
        return new TrialResult(id, attempts, 1, drift, Optional.empty(), 0);
    }
}
