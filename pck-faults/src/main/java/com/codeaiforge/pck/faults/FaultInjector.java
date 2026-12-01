/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.faults;

import com.codeaiforge.pck.core.model.IntentId;
import java.time.Duration;

/** Arms one fault for one intent, reports whether its trigger happened, and removes it afterwards. */
public interface FaultInjector {

    /**
     * Arms {@code fault} for the intent's next attempt.
     *
     * @param fault the fault
     * @param target the intent whose commit triggers it
     * @throws IllegalStateException if a fault is already armed
     */
    void arm(Fault fault, IntentId target);

    /**
     * Waits for the event that makes the armed fault count, for a lost response the target's commit of the intent. A
     * trial whose trigger was not observed did not test what its scenario claims.
     *
     * @return true if the trigger was observed within the timeout; always true for {@link Fault.NoFault}
     * @throws IllegalStateException if no fault is armed
     */
    boolean awaitTriggered(Duration timeout) throws InterruptedException;

    /** Removes any armed fault and restores normal traffic. Does nothing if none is armed. */
    void disarm();
}
