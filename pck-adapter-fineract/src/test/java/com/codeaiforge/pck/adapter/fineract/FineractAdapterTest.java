/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.fineract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.codeaiforge.pck.core.target.Environment;
import com.codeaiforge.pck.core.target.TargetConfig;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FineractAdapterTest {

    final FineractAdapter adapter = new FineractAdapter();

    @Test
    void refusesProductionBeforeAnythingElse() {
        assertThatIllegalStateException()
                .isThrownBy(() -> adapter.start(new TargetConfig("fineract", Environment.PRODUCTION, Map.of())));
    }

    @Test
    void isAStubUntilM2() {
        assertThat(adapter.name()).isEqualTo("fineract");
        assertThatThrownBy(() -> adapter.start(new TargetConfig("fineract", Environment.TEST, Map.of())))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("M2");
    }
}
