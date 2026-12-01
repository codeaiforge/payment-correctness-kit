/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.model.fixture;

import com.codeaiforge.pck.adapter.fixturea.FixtureA;
import com.codeaiforge.pck.oracle.internal.fixture.Hidden;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Random;
import java.util.UUID;

/** Deliberately breaks rules 1, 2, 4, 5, 6 and 7, for {@code RulesCatchViolationsTest}. */
public class ViolatesCore {

    public double rate;

    public Double boxed;

    public void takesDouble(double amount) {
        rate = amount;
    }

    public void takesBoxed(Double amount) {
        boxed = amount;
    }

    public Object breaksEverything() {
        return new Object[] {
            UUID.randomUUID(),
            Math.random(),
            new Random(),
            Instant.now(),
            LocalDateTime.now(),
            System.currentTimeMillis(),
            new FixtureA(),
            new Hidden(),
            new org.assertj.core.api.Condition<Object>()
        };
    }
}
