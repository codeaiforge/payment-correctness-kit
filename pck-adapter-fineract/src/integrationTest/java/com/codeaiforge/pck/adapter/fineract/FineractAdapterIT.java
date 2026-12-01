/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.fineract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.codeaiforge.pck.core.model.AccountRef;
import com.codeaiforge.pck.core.model.AttemptOutcome;
import com.codeaiforge.pck.core.model.AttemptOutcome.HttpOutcome;
import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.model.KeyPolicy;
import com.codeaiforge.pck.core.model.Money;
import com.codeaiforge.pck.core.model.Operation;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Against a real Apache Fineract®, from the images in versions.lock: every endpoint, as ADR-0012 and ADR-0015 say. */
@Testcontainers(disabledWithoutDocker = true)
class FineractAdapterIT {

    static final Duration TIMEOUT = Duration.ofSeconds(10);
    static final SplittableRandom RANDOM = new SplittableRandom(13);

    static FineractTarget target;
    static final Map<Endpoint, FineractAdapter> adapters = new EnumMap<>(Endpoint.class);

    @BeforeAll
    static void start() {
        target = FineractTarget.start(
                Map.of(Endpoint.REPAYMENT, 4, Endpoint.DEPOSIT, 4, Endpoint.TRANSFER, 4),
                LocalDate.now(ZoneOffset.UTC),
                1);
        for (Endpoint e : Endpoint.values()) {
            adapters.put(e, new FineractAdapter(e, Clock.systemUTC()));
        }
    }

    @AfterAll
    static void stop() {
        adapters.values().forEach(FineractAdapter::close);
        if (target != null) {
            target.close();
        }
    }

    static Operation operation(Endpoint e) {
        return adapters.get(e).operation(target, IntentId.random(RANDOM));
    }

    static AttemptOutcome send(Endpoint e, Operation op, KeyPolicy key) {
        return adapters.get(e).send(target, target.baseUri(), op, key, TIMEOUT);
    }

    static int executions(Endpoint e, Operation op) {
        return adapters.get(e).oracle(target).executions(List.of(op.intentId())).get(op.intentId());
    }

    static int status(AttemptOutcome outcome) {
        return ((HttpOutcome) outcome).status();
    }

    @ParameterizedTest
    @EnumSource(Endpoint.class)
    void oneOperationWithAKeyExecutesOnceItsCommitIsSignalledAndItsRetryIsReplayed(Endpoint e) throws Exception {
        Operation op = operation(e);
        KeyPolicy key = new KeyPolicy.SameKey("pck-" + op.intentId().value());

        assertThat(status(send(e, op, key))).isEqualTo(200);
        assertThat(adapters.get(e).commitSignal(target).awaitCommit(op.intentId(), TIMEOUT))
                .isTrue();
        assertThat(executions(e, op)).isEqualTo(1);

        assertThat(status(send(e, op, key))).as("same-key retry").isBetween(200, 299);
        assertThat(executions(e, op)).isEqualTo(1);
    }

    @ParameterizedTest
    @EnumSource(Endpoint.class)
    void aRetryWithoutAKeyExecutesTwice(Endpoint e) {
        Operation op = operation(e);
        assertThat(status(send(e, op, new KeyPolicy.NoKey()))).isEqualTo(200);
        assertThat(status(send(e, op, new KeyPolicy.NoKey()))).isEqualTo(200);
        assertThat(executions(e, op)).isEqualTo(2);
    }

    @ParameterizedTest
    @EnumSource(Endpoint.class)
    void balancesMoveByTheAmountOnTheAccountsTheOperationNames(Endpoint e) {
        Operation op = operation(e);
        Map<AccountRef, Money> before = adapters.get(e).oracle(target).balances();
        send(e, op, new KeyPolicy.SameKey("pck-" + op.intentId().value()));
        Map<AccountRef, Money> after = adapters.get(e).oracle(target).balances();

        BigDecimal one = new BigDecimal("1.00");
        BigDecimal accountChange = change(before, after, op.account());
        switch (e) {
            case REPAYMENT -> assertThat(accountChange).as("outstanding").isEqualByComparingTo(one.negate());
            case DEPOSIT -> assertThat(accountChange).isEqualByComparingTo(one);
            case TRANSFER -> {
                assertThat(accountChange).isEqualByComparingTo(one.negate());
                assertThat(change(before, after, op.counterparty().orElseThrow()))
                        .isEqualByComparingTo(one);
            }
        }
        assertThat(after.get(op.account()).currency().getCurrencyCode()).isEqualTo("USD");
    }

    static BigDecimal change(Map<AccountRef, Money> before, Map<AccountRef, Money> after, AccountRef account) {
        BigDecimal was = before.containsKey(account) ? before.get(account).amount() : BigDecimal.ZERO;
        return after.get(account).amount().subtract(was);
    }

    @Test
    void noCommitIsSignalledForAnIntentNeverSent() throws Exception {
        for (Endpoint e : Endpoint.values()) {
            assertThat(adapters.get(e)
                            .commitSignal(target)
                            .awaitCommit(IntentId.random(RANDOM), Duration.ofMillis(100)))
                    .isFalse();
        }
    }

    @Test
    void theOracleRoleCannotWrite() throws SQLException {
        try (Connection c = target.readOnlyDataSource().getConnection();
                Statement s = c.createStatement()) {
            assertThatExceptionOfType(SQLException.class)
                    .isThrownBy(() -> s.execute("DELETE FROM m_payment_detail"))
                    .withMessageContaining("permission denied");
        }
    }
}
