/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.versions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import org.junit.jupiter.api.Test;

class VersionsLockTest {

    @Test
    void everyImageIsPinnedByDigest() {
        for (String name :
                new String[] {"java-payment-service", "postgres", "kafka", "schema-registry", "wiremock", "toxiproxy"
                }) {
            assertThat(VersionsLock.image(name)).as(name).matches("[^@]+@sha256:[0-9a-f]{64}");
        }
    }

    @Test
    void unknownImageIsRefused() {
        assertThatIllegalStateException().isThrownBy(() -> VersionsLock.image("nope"));
    }
}
