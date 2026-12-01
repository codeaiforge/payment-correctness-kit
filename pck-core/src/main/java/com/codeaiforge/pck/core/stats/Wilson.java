/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.stats;

/** The Wilson score interval for a binomial proportion. */
public final class Wilson {

    /** The 97.5th percentile of the standard normal distribution. */
    static final double Z95 = 1.959963984540054;

    private Wilson() {}

    /**
     * @param events observed events, {@code 0 <= events <= n}
     * @param n trials, {@code n > 0}
     * @return the 95% Wilson score interval, clamped to [0, 1]
     */
    public static Interval ci95(int events, int n) {
        if (n <= 0 || events < 0 || events > n) {
            throw new IllegalArgumentException("need n > 0 and 0 <= events <= n: events=" + events + ", n=" + n);
        }
        double p = (double) events / n;
        double z2 = Z95 * Z95;
        double denominator = 1 + z2 / n;
        double centre = (p + z2 / (2.0 * n)) / denominator;
        double half = Z95 * Math.sqrt(p * (1 - p) / n + z2 / (4.0 * n * n)) / denominator;
        return new Interval(Math.max(0.0, centre - half), Math.min(1.0, centre + half));
    }
}
