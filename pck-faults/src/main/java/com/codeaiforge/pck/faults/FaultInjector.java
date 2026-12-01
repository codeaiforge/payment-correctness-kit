/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.faults;

import com.codeaiforge.pck.core.model.IntentId;

/** Arms one fault for one intent and removes it afterwards. */
public interface FaultInjector {

    /**
     * Arms {@code fault} so it fires when the target commits {@code target}.
     *
     * @param fault the fault
     * @param target the intent whose commit triggers it
     */
    void arm(Fault fault, IntentId target);

    /** Removes any armed fault and restores normal traffic. */
    void disarm();
}
