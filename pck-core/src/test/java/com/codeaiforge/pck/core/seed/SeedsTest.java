/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.seed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.codeaiforge.pck.core.model.CellId;
import com.codeaiforge.pck.core.model.ScenarioId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SeedsTest {

    // Vectors from the scaffold specification, computed independently.
    @ParameterizedTest
    @CsvSource({
        "C0,    reference-postgres-r1, 0,    -5824891199014115315",
        "F1-S2, fineract-postgres-r3,  0,    1000392358817144586",
        "F1-S2, fineract-postgres-r3,  2999, -6149120142578917096",
    })
    void matchesReferenceVectors(String scenario, String cell, int runIndex, long expected) {
        assertThat(Seeds.derive(new ScenarioId(scenario), new CellId(cell), runIndex))
                .isEqualTo(expected);
    }

    @Test
    void rejectsNegativeRunIndex() {
        assertThatIllegalArgumentException().isThrownBy(() -> Seeds.derive(new ScenarioId("C0"), new CellId("a"), -1));
    }
}
