/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.target;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNoException;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TargetTest {

    @Test
    void guardRejectsProduction() {
        assertThatIllegalStateException()
                .isThrownBy(() -> EnvironmentGuard.requireNonProduction(
                        new TargetConfig("reference", Environment.PRODUCTION, Map.of())));
        assertThatIllegalStateException().isThrownBy(() -> EnvironmentGuard.requireNonProduction(null));
    }

    @Test
    void guardAllowsTestAndStaging() {
        assertThatNoException()
                .isThrownBy(
                        () -> EnvironmentGuard.requireNonProduction(new TargetConfig("r", Environment.TEST, Map.of())));
        assertThatNoException()
                .isThrownBy(() ->
                        EnvironmentGuard.requireNonProduction(new TargetConfig("r", Environment.STAGING, Map.of())));
    }

    @Test
    void targetConfig() {
        Map<String, String> props = new HashMap<>(Map.of("k", "v"));
        TargetConfig c = new TargetConfig("reference", Environment.TEST, props);
        props.put("k", "changed");
        assertThat(c.properties()).containsEntry("k", "v");
        assertThatIllegalArgumentException().isThrownBy(() -> new TargetConfig("", Environment.TEST, Map.of()));
        assertThatIllegalArgumentException().isThrownBy(() -> new TargetConfig("r", null, Map.of()));
    }
}
