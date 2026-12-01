/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.intent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.codeaiforge.pck.core.model.AccountRef;
import com.codeaiforge.pck.core.model.AttemptOutcome.HttpOutcome;
import com.codeaiforge.pck.core.model.Intent;
import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.model.KeyPolicy;
import com.codeaiforge.pck.core.model.Money;
import com.codeaiforge.pck.core.model.Operation;
import com.codeaiforge.pck.core.model.OperationKind;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class IntentLogTest {

    static Intent intent(IntentId id) {
        Operation op = new Operation(
                id,
                OperationKind.DEPOSIT,
                new AccountRef("acc-1"),
                Optional.empty(),
                new Money(BigDecimal.ONE, Currency.getInstance("EUR")));
        return new Intent(op, new KeyPolicy.NoKey(), Instant.EPOCH);
    }

    @Test
    void rejectsDuplicates() {
        InMemoryIntentLog log = new InMemoryIntentLog();
        IntentId id = IntentId.random(new SplittableRandom(1));
        log.record(intent(id));
        assertThat(log.contains(id)).isTrue();
        assertThatIllegalStateException().isThrownBy(() -> log.record(intent(id)));
        assertThat(log.all()).hasSize(1);
    }

    @Test
    void safeUnderSixteenConcurrentWriters() throws Exception {
        InMemoryIntentLog log = new InMemoryIntentLog();
        int writers = 16;
        int perWriter = 1_000;
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(writers)) {
            for (int w = 0; w < writers; w++) {
                SplittableRandom rng = new SplittableRandom(w);
                futures.add(pool.submit(() -> {
                    start.await();
                    for (int i = 0; i < perWriter; i++) {
                        log.record(intent(IntentId.random(rng)));
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> f : futures) {
                f.get();
            }
        }
        assertThat(log.all()).hasSize(writers * perWriter);
    }

    @Test
    void gateRefusesUnloggedIntentBeforeSending() {
        AttemptGate gate = new AttemptGate(new InMemoryIntentLog(), Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
        AtomicBoolean sent = new AtomicBoolean();
        IntentId id = IntentId.random(new SplittableRandom(2));
        assertThatIllegalStateException()
                .isThrownBy(() -> gate.permit(id, 1, () -> {
                    sent.set(true);
                    return new HttpOutcome(200, Duration.ZERO);
                }))
                .withMessageStartingWith("intent not logged: ");
        assertThat(sent).isFalse();
    }

    @Test
    void gatePermitsLoggedIntent() {
        InMemoryIntentLog log = new InMemoryIntentLog();
        IntentId id = IntentId.random(new SplittableRandom(3));
        log.record(intent(id));
        AttemptGate gate = new AttemptGate(log, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
        assertThat(gate.permit(id, 1, () -> new HttpOutcome(200, Duration.ZERO)).sentAt())
                .isEqualTo(Instant.EPOCH);
    }
}
