/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.codeaiforge.pck.core.model.AccountRef;
import com.codeaiforge.pck.core.model.AttemptOutcome;
import com.codeaiforge.pck.core.model.AttemptOutcome.HttpOutcome;
import com.codeaiforge.pck.core.model.AttemptOutcome.TimedOut;
import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.model.KeyPolicy;
import com.codeaiforge.pck.core.model.Money;
import com.codeaiforge.pck.core.model.Operation;
import com.codeaiforge.pck.core.model.OperationKind;
import com.codeaiforge.pck.core.target.Environment;
import com.codeaiforge.pck.core.target.TargetConfig;
import com.codeaiforge.pck.faults.Fault;
import com.codeaiforge.pck.faults.FaultProxy;
import com.codeaiforge.pck.faults.ToxiproxyFaultInjector;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SplittableRandom;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Against the real reference target, from the images in versions.lock. */
@Testcontainers(disabledWithoutDocker = true)
class ReferenceAdapterIT {

    static final Duration TIMEOUT = Duration.ofSeconds(10);
    static final SplittableRandom RANDOM = new SplittableRandom(1);

    static ReferenceAdapter adapter;
    static ReferenceTarget target;

    @BeforeAll
    static void start() {
        adapter = new ReferenceAdapter();
        target = (ReferenceTarget) adapter.start(new TargetConfig("reference", Environment.TEST, Map.of()));
    }

    @AfterAll
    static void stop() {
        if (target != null) {
            target.close();
        }
        adapter.close();
    }

    static Operation transfer() {
        return new Operation(
                IntentId.random(RANDOM),
                OperationKind.TRANSFER,
                new AccountRef(ReferenceAdapter.ACCOUNT),
                Optional.of(new AccountRef(ReferenceAdapter.COUNTERPARTY)),
                new Money(new BigDecimal("1.00"), Currency.getInstance("EUR")));
    }

    int executions(IntentId id) {
        return adapter.oracle(target).executions(List.of(id)).get(id);
    }

    static int status(AttemptOutcome outcome) {
        return ((HttpOutcome) outcome).status();
    }

    @Test
    void oneOperationExecutesOnceAndItsCommitIsSignalled() throws Exception {
        Operation op = transfer();
        KeyPolicy key = new KeyPolicy.SameKey("it-" + op.intentId().value());
        assertThat(status(adapter.send(target, target.baseUri(), op, key, TIMEOUT)))
                .isEqualTo(201);
        assertThat(adapter.commitSignal(target).awaitCommit(op.intentId(), TIMEOUT))
                .isTrue();
        assertThat(executions(op.intentId())).isEqualTo(1);

        assertThat(status(adapter.send(target, target.baseUri(), op, key, TIMEOUT)))
                .as("replay")
                .isEqualTo(201);
        assertThat(executions(op.intentId())).isEqualTo(1);
    }

    @Test
    void lostResponseAfterCommitTimesOutTheClientButTheLedgerShowsOneExecution() throws Exception {
        Operation op = transfer();
        KeyPolicy key = new KeyPolicy.SameKey("it-" + op.intentId().value());
        try (FaultProxy proxy = FaultProxy.start(target.baseUri())) {
            ToxiproxyFaultInjector faults = new ToxiproxyFaultInjector(proxy, adapter.commitSignal(target));
            faults.arm(new Fault.LostResponseAfterCommit(), op.intentId());
            try {
                assertThat(adapter.send(target, proxy.uri(), op, key, Duration.ofSeconds(3)))
                        .isInstanceOf(TimedOut.class);
                assertThat(faults.awaitTriggered(TIMEOUT))
                        .as("the target committed")
                        .isTrue();
            } finally {
                faults.disarm();
            }
            assertThat(executions(op.intentId())).isEqualTo(1);

            assertThat(status(adapter.send(target, proxy.uri(), op, key, TIMEOUT)))
                    .as("after disarm, the retry is answered")
                    .isEqualTo(201);
            assertThat(executions(op.intentId())).isEqualTo(1);
        }
    }

    @Test
    void noKeyRetryExecutesTwice() {
        Operation op = transfer();
        assertThat(status(adapter.send(target, target.baseUri(), op, new KeyPolicy.NoKey(), TIMEOUT)))
                .isEqualTo(201);
        assertThat(status(adapter.send(target, target.baseUri(), op, new KeyPolicy.NoKey(), TIMEOUT)))
                .isEqualTo(201);
        assertThat(executions(op.intentId())).isEqualTo(2);
    }

    @Test
    void bypassMakesTheOracleSeeADuplicate() {
        Operation op = transfer();
        KeyPolicy key = new KeyPolicy.SameKey("it-" + op.intentId().value());
        var bypass = adapter.idempotencyBypass().orElseThrow();
        bypass.enable();
        try {
            adapter.send(target, target.baseUri(), op, key, TIMEOUT);
            adapter.send(target, target.baseUri(), op, key, TIMEOUT);
        } finally {
            bypass.disable();
        }
        assertThat(executions(op.intentId())).isEqualTo(2);
    }

    @Test
    void noCommitIsSignalledForAnIntentNeverSent() throws Exception {
        assertThat(adapter.commitSignal(target).awaitCommit(IntentId.random(RANDOM), Duration.ofMillis(100)))
                .isFalse();
    }

    @Test
    void balancesNetToZeroPerCurrency() {
        adapter.send(target, target.baseUri(), transfer(), new KeyPolicy.NoKey(), TIMEOUT);
        Map<AccountRef, Money> balances = adapter.oracle(target).balances();
        assertThat(balances.get(new AccountRef(ReferenceAdapter.ACCOUNT)).amount())
                .isNegative();
        assertThat(balances.values().stream().map(Money::amount).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isZero();
    }

    @Test
    void theOracleRoleCannotWrite() throws SQLException {
        try (Connection c = target.readOnlyDataSource().getConnection();
                Statement s = c.createStatement()) {
            assertThatExceptionOfType(SQLException.class)
                    .isThrownBy(() -> s.execute("DELETE FROM payment"))
                    .withMessageContaining("permission denied");
        }
    }

    @Test
    void theServiceIsKilledAfterItsClaimAndBeforeItsPaymentCommits() throws Exception {
        Operation op = transfer();
        KeyPolicy key = new KeyPolicy.SameKey("it-" + op.intentId().value());
        var crash = adapter.crashPoint(target).orElseThrow();
        java.util.concurrent.CompletableFuture<AttemptOutcome> attempt;
        try (var hold = crash.hold(op)) {
            attempt = java.util.concurrent.CompletableFuture.supplyAsync(
                    () -> adapter.send(target, target.baseUri(), op, key, Duration.ofSeconds(5)));
            assertThat(hold.awaitClaim(TIMEOUT)).as("claimed").isTrue();
            hold.killClaimant();
        }
        assertThat(attempt.get().definitive())
                .as("no answer from a killed service")
                .isFalse();
        assertThat(executions(op.intentId()))
                .as("killed before the payment committed")
                .isZero();
        assertThat(status(adapter.send(target, target.baseUri(), transfer(), new KeyPolicy.NoKey(), TIMEOUT)))
                .as("the restarted service serves again")
                .isEqualTo(201);
    }
}
