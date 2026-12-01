/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.scenarios;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.codeaiforge.pck.core.model.AccountRef;
import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.model.Money;
import com.codeaiforge.pck.core.model.Operation;
import com.codeaiforge.pck.core.model.OperationKind;
import java.math.BigDecimal;
import java.util.Currency;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Drift = Σ over accounts of |actual change − expected change|, expected from one execution of the intent. */
class DriftTest {

    static final AccountRef A = new AccountRef("A");
    static final AccountRef B = new AccountRef("B");
    static final AccountRef C = new AccountRef("C");
    static final Operation TRANSFER = new Operation(
            new IntentId(new UUID(0x4000L, 1)),
            OperationKind.TRANSFER,
            A,
            Optional.of(B),
            new Money(new BigDecimal("1.00"), Currency.getInstance("EUR")));

    static Money eur(String amount) {
        return new Money(new BigDecimal(amount), Currency.getInstance("EUR"));
    }

    static Money usd(String amount) {
        return new Money(new BigDecimal(amount), Currency.getInstance("USD"));
    }

    @Test
    void exactlyOnceIsZero() {
        assertThat(Trial.drift(Map.of(A, eur("10.00")), Map.of(A, eur("9.00"), B, eur("1.00")), TRANSFER))
                .isEqualByComparingTo("0");
    }

    @Test
    void aDuplicateTransferIsTwiceTheAmount() {
        assertThat(Trial.drift(Map.of(A, eur("10.00")), Map.of(A, eur("8.00"), B, eur("2.00")), TRANSFER))
                .isEqualByComparingTo("2.00");
    }

    @Test
    void aMissedTransferIsTwiceTheAmount() {
        assertThat(Trial.drift(Map.of(A, eur("10.00")), Map.of(A, eur("10.00")), TRANSFER))
                .isEqualByComparingTo("2.00");
    }

    @Test
    void anAccountTheIntentNeverTouchedCountsToo() {
        assertThat(Trial.drift(
                        Map.of(A, eur("10.00"), C, eur("5.00")),
                        Map.of(A, eur("9.00"), B, eur("1.00"), C, eur("4.50")),
                        TRANSFER))
                .isEqualByComparingTo("0.50");
    }

    static Operation single(OperationKind kind) {
        return new Operation(new IntentId(new UUID(0x4000L, 2)), kind, A, Optional.empty(), eur("1.00"));
    }

    @Test
    void aDepositCreditsItsAccount() {
        Operation deposit = single(OperationKind.DEPOSIT);
        assertThat(Trial.drift(Map.of(A, eur("5.00")), Map.of(A, eur("6.00")), deposit))
                .isEqualByComparingTo("0");
        assertThat(Trial.drift(Map.of(A, eur("5.00")), Map.of(A, eur("7.00")), deposit))
                .as("duplicate")
                .isEqualByComparingTo("1.00");
    }

    @Test
    void aRepaymentLowersItsLoansOutstandingBalance() {
        Operation repayment = single(OperationKind.REPAYMENT);
        assertThat(Trial.drift(Map.of(A, eur("1000.00")), Map.of(A, eur("999.00")), repayment))
                .isEqualByComparingTo("0");
        assertThat(Trial.drift(Map.of(A, eur("1000.00")), Map.of(A, eur("1000.00")), repayment))
                .as("missed")
                .isEqualByComparingTo("1.00");
    }

    @Test
    void kindsWithoutAnExpectedChangeAreRefused() {
        assertThatIllegalStateException().isThrownBy(() -> Trial.expectedChanges(single(OperationKind.WITHDRAWAL)));
    }

    @Test
    void anUnmovedAccountInAnotherCurrencyIsIgnoredAndAMovedOneRefused() {
        assertThat(Trial.drift(
                        Map.of(A, eur("10.00"), C, usd("5.00")),
                        Map.of(A, eur("9.00"), B, eur("1.00"), C, usd("5.00")),
                        TRANSFER))
                .isEqualByComparingTo("0");
        assertThatIllegalStateException()
                .isThrownBy(() -> Trial.drift(
                        Map.of(C, usd("5.00")), Map.of(A, eur("-1.00"), B, eur("1.00"), C, usd("4.00")), TRANSFER));
    }
}
