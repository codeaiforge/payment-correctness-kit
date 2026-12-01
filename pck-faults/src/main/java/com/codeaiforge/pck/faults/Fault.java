/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.faults;

import java.time.Duration;

/** A fault injected into one trial. Every fault fires on the target's commit signal, never on a fixed delay. */
public sealed interface Fault
        permits Fault.NoFault, Fault.LostResponseAfterCommit, Fault.DelayBeyondTimeout, Fault.KillProcessAfterClaim {

    /** No fault: the negative control's condition. */
    record NoFault() implements Fault {}

    /** The response is dropped after the target committed, so the client sees a timeout for work that was done. */
    record LostResponseAfterCommit() implements Fault {}

    /**
     * The response is held back past the client's timeout once the target committed.
     *
     * @param extra how far beyond the timeout; strictly positive
     */
    record DelayBeyondTimeout(Duration extra) implements Fault {
        public DelayBeyondTimeout {
            if (extra == null || extra.isNegative() || extra.isZero()) {
                throw new IllegalArgumentException("extra delay must be > 0: " + extra);
            }
        }
    }

    /** The target process is killed after it claimed the idempotency key and before it recorded the outcome. */
    record KillProcessAfterClaim() implements Fault {}
}
