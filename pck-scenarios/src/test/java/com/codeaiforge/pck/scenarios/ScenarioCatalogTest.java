/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.scenarios;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.codeaiforge.pck.core.model.ScenarioId;
import com.codeaiforge.pck.core.scenario.Family;
import org.junit.jupiter.api.Test;

class ScenarioCatalogTest {

    @Test
    void hasTheNineEntriesInOrder() {
        assertThat(ScenarioCatalog.all())
                .extracting(d -> d.id().value())
                .containsExactly("C0", "F1-S1", "F1-S2", "F1-S3", "F1-S4", "F1-S5", "F1-S6", "F1-S7", "F1-S8")
                .doesNotHaveDuplicates();
    }

    @Test
    void exactlyTwoControls() {
        assertThat(ScenarioCatalog.all().stream().filter(ScenarioDescriptor::control))
                .extracting(d -> d.id().value())
                .containsExactly("C0", "F1-S3");
    }

    @Test
    void everyTitleAndQuestionIsSet() {
        assertThat(ScenarioCatalog.all()).allSatisfy(d -> {
            assertThat(d.title()).isNotBlank();
            assertThat(d.question()).isNotBlank();
        });
    }

    @Test
    void find() {
        assertThat(ScenarioCatalog.find(new ScenarioId("F1-S2")))
                .hasValueSatisfying(d -> assertThat(d.family()).isEqualTo(Family.F1));
        assertThat(ScenarioCatalog.find(new ScenarioId("F2-S1"))).isEmpty();
    }

    @Test
    void descriptorValidation() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ScenarioDescriptor(new ScenarioId("C0"), Family.CONTROL, " ", "q", true));
    }
}
