/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.scenario;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.codeaiforge.pck.core.intent.InMemoryIntentLog;
import com.codeaiforge.pck.core.model.Attempt;
import com.codeaiforge.pck.core.model.AttemptOutcome;
import com.codeaiforge.pck.core.model.AttemptOutcome.HttpOutcome;
import com.codeaiforge.pck.core.model.AttemptOutcome.TimedOut;
import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.model.KeyPolicy;
import com.codeaiforge.pck.core.model.Money;
import com.codeaiforge.pck.core.model.Operation;
import com.codeaiforge.pck.core.target.CommitSignal;
import com.codeaiforge.pck.core.target.LedgerOracle;
import com.codeaiforge.pck.core.target.TargetAdapter;
import com.codeaiforge.pck.core.target.TargetConfig;
import com.codeaiforge.pck.core.target.TargetHandle;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.SplittableRandom;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ScenarioTypesTest {

    static final IntentId ID = new IntentId(new UUID(0, 1));
    static final Money ZERO = new Money(BigDecimal.ZERO, Currency.getInstance("EUR"));

    static Attempt attempt(AttemptOutcome o) {
        return new Attempt(ID, 1, Instant.EPOCH, o);
    }

    static TrialResult result(int executions, AttemptOutcome... outcomes) {
        List<Attempt> attempts = java.util.Arrays.stream(outcomes)
                .map(ScenarioTypesTest::attempt)
                .toList();
        return new TrialResult(ID, attempts, executions, ZERO, Optional.of(Duration.ZERO), 7L);
    }

    @Test
    void trialResultDerivedFlags() {
        HttpOutcome ok = new HttpOutcome(200, Duration.ZERO);
        TimedOut timeout = new TimedOut(Duration.ofSeconds(1));
        assertThat(result(2, ok).duplicate()).isTrue();
        assertThat(result(1, ok).duplicate()).isFalse();
        assertThat(result(0, timeout, ok).missed()).isTrue();
        assertThat(result(0, timeout).missed()).isFalse();
        assertThat(result(0, new HttpOutcome(500, Duration.ZERO)).missed()).isFalse();
        assertThat(result(1, ok).missed()).isFalse();
    }

    @Test
    void trialResultValidation() {
        assertThatIllegalArgumentException().isThrownBy(() -> result(-1));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new TrialResult(ID, null, 0, ZERO, Optional.of(Duration.ZERO), 0));
    }

    @Test
    void verdicts() {
        assertThat(new Verdict.Holds("0 of 3000").summary()).isEqualTo("0 of 3000");
        assertThat(new Verdict.Refuted("5 of 3000").summary()).isEqualTo("5 of 3000");
        assertThat(new Verdict.Void("C0 failed").reason()).isEqualTo("C0 failed");
        assertThatIllegalArgumentException().isThrownBy(() -> new Verdict.Holds(""));
        assertThatIllegalArgumentException().isThrownBy(() -> new Verdict.Refuted(null));
        assertThatIllegalArgumentException().isThrownBy(() -> new Verdict.Void(" "));
    }

    @Test
    void trialContext() {
        TargetAdapter adapter = new NoopAdapter();
        TargetHandle handle = new NoopHandle();
        Clock clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);
        var log = new InMemoryIntentLog();
        var rng = new SplittableRandom(1);
        assertThat(new TrialContext(adapter, handle, handle.baseUri(), log, rng, clock, 1L, 0).runIndex())
                .isZero();
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new TrialContext(adapter, handle, handle.baseUri(), log, rng, clock, 1L, -1));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new TrialContext(adapter, handle, handle.baseUri(), log, rng, null, 1L, 0));
    }

    static final class NoopHandle implements TargetHandle {
        @Override
        public URI baseUri() {
            return URI.create("http://localhost");
        }

        @Override
        public void close() {}
    }

    static final class NoopAdapter implements TargetAdapter {
        @Override
        public String name() {
            return "noop";
        }

        @Override
        public TargetHandle start(TargetConfig config) {
            return new NoopHandle();
        }

        @Override
        public Operation operation(TargetHandle t, IntentId id) {
            throw new UnsupportedOperationException();
        }

        @Override
        public AttemptOutcome send(TargetHandle t, URI endpoint, Operation o, KeyPolicy k, Duration timeout) {
            return new TimedOut(timeout);
        }

        @Override
        public LedgerOracle oracle(TargetHandle t) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CommitSignal commitSignal(TargetHandle t) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void close() {}
    }
}
