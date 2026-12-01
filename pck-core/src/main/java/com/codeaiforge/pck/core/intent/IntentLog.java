/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.intent;

import com.codeaiforge.pck.core.model.Intent;
import com.codeaiforge.pck.core.model.IntentId;
import java.util.List;

/** The client's record of every intent, written before its first attempt (invariant 2). */
public interface IntentLog {

    /**
     * Records an intent.
     *
     * @throws IllegalStateException if an intent with the same id is already recorded
     */
    void record(Intent intent);

    /** @return whether the intent is recorded */
    boolean contains(IntentId id);

    /** @return every recorded intent, in recording order */
    List<Intent> all();
}
