/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.faults;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class FaultTest {

    @Test
    void delayBeyondTimeoutNeedsPositiveExtra() {
        assertThat(new Fault.DelayBeyondTimeout(Duration.ofMillis(1)).extra()).hasMillis(1);
        assertThatIllegalArgumentException().isThrownBy(() -> new Fault.DelayBeyondTimeout(Duration.ZERO));
        assertThatIllegalArgumentException().isThrownBy(() -> new Fault.DelayBeyondTimeout(Duration.ofMillis(-1)));
        assertThatIllegalArgumentException().isThrownBy(() -> new Fault.DelayBeyondTimeout(null));
    }

    @Test
    void statelessFaultsAreValues() {
        assertThat(new Fault.NoFault()).isEqualTo(new Fault.NoFault());
        assertThat(new Fault.LostResponseAfterCommit()).isEqualTo(new Fault.LostResponseAfterCommit());
        assertThat(new Fault.KillProcessAfterClaim()).isEqualTo(new Fault.KillProcessAfterClaim());
    }
}
