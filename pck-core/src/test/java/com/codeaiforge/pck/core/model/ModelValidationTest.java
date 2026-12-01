/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.codeaiforge.pck.core.model.AttemptOutcome.ConnectionFailed;
import com.codeaiforge.pck.core.model.AttemptOutcome.HttpOutcome;
import com.codeaiforge.pck.core.model.AttemptOutcome.TimedOut;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Currency;
import java.util.Optional;
import java.util.SplittableRandom;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class ModelValidationTest {

    static final Currency EUR = Currency.getInstance("EUR");
    static final IntentId ID = new IntentId(new UUID(1, 2));
    static final AccountRef ACC = new AccountRef("acc-1");
    static final Money TEN = new Money(new BigDecimal("10.00"), EUR);

    @Test
    void intentId() {
        assertThat(ID.value()).isEqualTo(new UUID(1, 2));
        assertThatIllegalArgumentException().isThrownBy(() -> new IntentId(null));
    }

    @Test
    void intentIdRandomIsVersion4AndReproducible() {
        IntentId a = IntentId.random(new SplittableRandom(42));
        IntentId b = IntentId.random(new SplittableRandom(42));
        assertThat(a).isEqualTo(b);
        assertThat(a.value().version()).isEqualTo(4);
        assertThat(a.value().variant()).isEqualTo(2);
    }

    @Test
    void accountRef() {
        assertThat(ACC.value()).isEqualTo("acc-1");
        assertThatIllegalArgumentException().isThrownBy(() -> new AccountRef(" "));
        assertThatIllegalArgumentException().isThrownBy(() -> new AccountRef(null));
    }

    @Test
    void money() {
        assertThat(new Money(new BigDecimal("1"), Currency.getInstance("JPY")).amount())
                .isEqualByComparingTo("1");
        assertThatIllegalArgumentException().isThrownBy(() -> new Money(new BigDecimal("1.001"), EUR));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Money(new BigDecimal("1.5"), Currency.getInstance("JPY")));
        assertThatIllegalArgumentException().isThrownBy(() -> new Money(null, EUR));
        assertThatIllegalArgumentException().isThrownBy(() -> new Money(BigDecimal.ONE, null));
        assertThatIllegalArgumentException().isThrownBy(() -> new Money(BigDecimal.ONE, Currency.getInstance("XXX")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"C0", "F1-S1", "F4-S12"})
    void scenarioIdAccepts(String id) {
        assertThat(new ScenarioId(id).value()).isEqualTo(id);
    }

    @ParameterizedTest
    @ValueSource(strings = {"F0-S1", "F1-S0", "f1-s1", "C1", ""})
    void scenarioIdRejects(String id) {
        assertThatIllegalArgumentException().isThrownBy(() -> new ScenarioId(id));
    }

    @Test
    void cellId() {
        assertThat(new CellId("fineract-postgres-r3").value()).isEqualTo("fineract-postgres-r3");
        for (String bad : new String[] {"Fineract", "a--b", "-a", "a-", "a_b", ""}) {
            assertThatIllegalArgumentException().isThrownBy(() -> new CellId(bad));
        }
    }

    @Test
    void operationCounterpartyOnlyForTransfer() {
        AccountRef other = new AccountRef("acc-2");
        assertThat(new Operation(ID, OperationKind.TRANSFER, ACC, Optional.of(other), TEN).counterparty())
                .contains(other);
        assertThat(new Operation(ID, OperationKind.DEPOSIT, ACC, Optional.empty(), TEN).kind())
                .isEqualTo(OperationKind.DEPOSIT);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Operation(ID, OperationKind.TRANSFER, ACC, Optional.empty(), TEN));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Operation(ID, OperationKind.PAYMENT, ACC, Optional.of(other), TEN));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Operation(ID, OperationKind.PAYMENT, ACC, Optional.empty(), null));
    }

    @Test
    void keyPolicies() {
        String max = "k".repeat(63);
        assertThat(new KeyPolicy.SameKey(max).key()).hasSize(63);
        assertThatIllegalArgumentException().isThrownBy(() -> new KeyPolicy.SameKey(max + "k"));
        assertThatIllegalArgumentException().isThrownBy(() -> new KeyPolicy.SameKey(""));
        assertThat(new KeyPolicy.NoKey()).isEqualTo(new KeyPolicy.NoKey()); // no state, nothing to reject
        assertThat(new KeyPolicy.ReusedKeyDifferentPayload("k", ID).originalIntent())
                .isEqualTo(ID);
        assertThatIllegalArgumentException().isThrownBy(() -> new KeyPolicy.ReusedKeyDifferentPayload("k", null));
        assertThatIllegalArgumentException().isThrownBy(() -> new KeyPolicy.ReusedKeyDifferentPayload(" ", ID));
    }

    @Test
    void intent() {
        Operation op = new Operation(ID, OperationKind.DEPOSIT, ACC, Optional.empty(), TEN);
        assertThat(new Intent(op, new KeyPolicy.NoKey(), Instant.EPOCH).intentId())
                .isEqualTo(ID);
        assertThatIllegalArgumentException().isThrownBy(() -> new Intent(op, null, Instant.EPOCH));
    }

    @Test
    void attempt() {
        HttpOutcome ok = new HttpOutcome(200, Duration.ofMillis(5));
        assertThat(new Attempt(ID, 1, Instant.EPOCH, ok).attemptNumber()).isEqualTo(1);
        assertThatIllegalArgumentException().isThrownBy(() -> new Attempt(ID, 0, Instant.EPOCH, ok));
        assertThatIllegalArgumentException().isThrownBy(() -> new Attempt(ID, 1, Instant.EPOCH, null));
    }

    @Test
    void outcomes() {
        assertThat(new HttpOutcome(100, Duration.ZERO).successful()).isFalse();
        assertThat(new HttpOutcome(201, Duration.ZERO).successful()).isTrue();
        assertThatIllegalArgumentException().isThrownBy(() -> new HttpOutcome(99, Duration.ZERO));
        assertThatIllegalArgumentException().isThrownBy(() -> new HttpOutcome(600, Duration.ZERO));
        assertThatIllegalArgumentException().isThrownBy(() -> new HttpOutcome(200, Duration.ofMillis(-1)));
        assertThat(new TimedOut(Duration.ofSeconds(1)).after()).hasSeconds(1);
        assertThatIllegalArgumentException().isThrownBy(() -> new TimedOut(null));
        assertThat(new ConnectionFailed("reset").reason()).isEqualTo("reset");
        assertThatIllegalArgumentException().isThrownBy(() -> new ConnectionFailed(""));
    }

    @ParameterizedTest
    @CsvSource({
        "200, true", "201, true", "400, true", "409, true", "422, true",
        "408, false", "425, false", "429, false", "500, false", "503, false"
    })
    void definitiveAnswersAre2xxAnd4xxThatDoNotAskToRetry(int status, boolean definitive) {
        assertThat(new HttpOutcome(status, Duration.ZERO).definitive()).isEqualTo(definitive);
    }

    @Test
    void timeoutsAndFailedConnectionsAreNotDefinitive() {
        assertThat(new TimedOut(Duration.ofSeconds(5)).definitive()).isFalse();
        assertThat(new ConnectionFailed("ConnectException").definitive()).isFalse();
    }
}
