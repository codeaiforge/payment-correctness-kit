/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.stats;

/** The rule of three: an approximate 95% upper bound on a proportion when zero events were observed. */
public final class RuleOfThree {

    private RuleOfThree() {}

    /**
     * @param n trials with zero events, {@code n > 0}
     * @return {@code 3.0 / n}, capped at 1: a proportion cannot exceed it. The rule is meant for large {@code n} (the
     *     study uses 3,000); for {@code n <= 3} it bounds nothing.
     */
    public static double upper95(int n) {
        if (n <= 0) {
            throw new IllegalArgumentException("n must be > 0: " + n);
        }
        return Math.min(1.0, 3.0 / n);
    }
}
