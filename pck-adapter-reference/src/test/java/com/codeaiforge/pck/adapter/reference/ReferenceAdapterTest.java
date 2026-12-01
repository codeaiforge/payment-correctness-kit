/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.codeaiforge.pck.core.target.Environment;
import com.codeaiforge.pck.core.target.TargetConfig;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ReferenceAdapterTest {

    final ReferenceAdapter adapter = new ReferenceAdapter();

    @Test
    void refusesProductionBeforeAnythingElse() {
        assertThatIllegalStateException()
                .isThrownBy(() -> adapter.start(new TargetConfig("reference", Environment.PRODUCTION, Map.of())));
    }

    @Test
    void isAStubUntilM1() {
        assertThat(adapter.name()).isEqualTo("reference");
        assertThatThrownBy(() -> adapter.start(new TargetConfig("reference", Environment.TEST, Map.of())))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("M1");
    }
}
