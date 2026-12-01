/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.intent;

import com.codeaiforge.pck.core.model.Intent;
import com.codeaiforge.pck.core.model.IntentId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** A thread-safe, in-memory {@link IntentLog}. */
public final class InMemoryIntentLog implements IntentLog {

    // ponytail: one lock for the whole log; trials log one intent each, so contention is negligible.
    private final Map<IntentId, Intent> intents = new LinkedHashMap<>();

    @Override
    public synchronized void record(Intent intent) {
        Objects.requireNonNull(intent, "intent must not be null");
        if (intents.putIfAbsent(intent.intentId(), intent) != null) {
            throw new IllegalStateException(
                    "intent already logged: " + intent.intentId().value());
        }
    }

    @Override
    public synchronized boolean contains(IntentId id) {
        return intents.containsKey(id);
    }

    @Override
    public synchronized List<Intent> all() {
        return List.copyOf(intents.values());
    }
}
