/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class StatsTest {

    // Reference values from the scaffold specification (Wilson 1927, z = 1.959963984540054).
    @ParameterizedTest
    @CsvSource({
        "0,  3000, 0.000000, 0.001279",
        "5,  100,  0.021544, 0.111750",
        "1,  1000, 0.000177, 0.005643",
        "50, 1000, 0.038130, 0.065314",
    })
    void wilsonMatchesReferenceValues(int events, int n, double lower, double upper) {
        Interval ci = Wilson.ci95(events, n);
        assertThat(ci.lower()).isCloseTo(lower, within(1e-6));
        assertThat(ci.upper()).isCloseTo(upper, within(1e-6));
    }

    @Test
    void wilsonRejectsInvalidInput() {
        assertThatIllegalArgumentException().isThrownBy(() -> Wilson.ci95(0, 0));
        assertThatIllegalArgumentException().isThrownBy(() -> Wilson.ci95(-1, 10));
        assertThatIllegalArgumentException().isThrownBy(() -> Wilson.ci95(11, 10));
    }

    @Test
    void ruleOfThree() {
        assertThat(RuleOfThree.upper95(3000)).isEqualTo(0.001);
        assertThat(RuleOfThree.upper95(1000)).isEqualTo(0.003);
        assertThat(RuleOfThree.upper95(4)).isEqualTo(0.75);
        assertThat(RuleOfThree.upper95(3)).as("capped").isEqualTo(1.0);
        assertThat(RuleOfThree.upper95(1)).as("capped").isEqualTo(1.0);
        assertThatIllegalArgumentException().isThrownBy(() -> RuleOfThree.upper95(0));
    }

    @Test
    void interval() {
        assertThat(new Interval(0.1, 0.2).upper()).isEqualTo(0.2);
        assertThatIllegalArgumentException().isThrownBy(() -> new Interval(0.3, 0.2));
        assertThatIllegalArgumentException().isThrownBy(() -> new Interval(Double.NaN, 0.2));
    }
}
