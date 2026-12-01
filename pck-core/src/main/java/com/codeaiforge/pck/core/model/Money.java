/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.model;

import java.math.BigDecimal;
import java.util.Currency;

/**
 * An exact amount in one currency. There is deliberately no {@code double} constructor.
 *
 * @param amount the amount; its scale may not exceed the currency's minor units
 * @param currency the ISO 4217 currency; must have minor units defined
 */
public record Money(BigDecimal amount, Currency currency) {

    public Money {
        if (amount == null || currency == null) {
            throw new IllegalArgumentException("amount and currency must not be null");
        }
        int digits = currency.getDefaultFractionDigits();
        if (digits < 0) {
            throw new IllegalArgumentException("currency has no minor unit: " + currency);
        }
        if (amount.scale() > digits) {
            throw new IllegalArgumentException(
                    "amount " + amount + " has more than " + digits + " fraction digits for " + currency);
        }
    }
}
