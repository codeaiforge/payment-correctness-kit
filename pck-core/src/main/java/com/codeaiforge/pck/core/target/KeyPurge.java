/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.target;

import com.codeaiforge.pck.core.model.IntentId;
import java.time.Duration;

/**
 * Makes the target forget the idempotency keys it has processed, through its own purge, never by moving clocks or
 * writing to its database (F1-S5, ADR-0020).
 */
public interface KeyPurge {

    /**
     * Runs the target's purge and returns once the stored key of {@code intent} is gone.
     *
     * @param intent an intent the target has processed
     * @param timeout how long to wait at most for the record to disappear
     * @return true if the record is gone within the timeout
     * @throws InterruptedException if interrupted while waiting
     */
    boolean purge(IntentId intent, Duration timeout) throws InterruptedException;
}
