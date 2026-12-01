/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.target;

import com.codeaiforge.pck.core.model.IntentId;
import java.time.Duration;

/** Tells fault triggers when the target has committed an intent, so faults never rely on timing (invariant 4). */
public interface CommitSignal {

    /**
     * @param id the intent to wait for
     * @param timeout how long to wait at most
     * @return true if the commit was observed within the timeout
     * @throws InterruptedException if interrupted while waiting
     */
    boolean awaitCommit(IntentId id, Duration timeout) throws InterruptedException;
}
