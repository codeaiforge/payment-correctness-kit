/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.genericrest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.codeaiforge.pck.core.target.Environment;
import com.codeaiforge.pck.core.target.TargetConfig;
import java.util.Map;
import org.junit.jupiter.api.Test;

class GenericRestAdapterTest {

    final GenericRestAdapter adapter = new GenericRestAdapter(GenericRestConfigTest.readmeExample());

    @Test
    void refusesProductionBeforeAnythingElse() {
        assertThatIllegalStateException()
                .isThrownBy(() -> adapter.start(new TargetConfig("generic-rest", Environment.PRODUCTION, Map.of())));
    }

    @Test
    void isAStubUntilM3() {
        assertThat(adapter.name()).isEqualTo("generic-rest");
        assertThatThrownBy(() -> adapter.start(new TargetConfig("generic-rest", Environment.TEST, Map.of())))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("M3");
    }
}
