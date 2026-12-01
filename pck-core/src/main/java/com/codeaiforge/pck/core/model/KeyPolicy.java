/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.model;

/** How an attempt uses an idempotency key. */
public sealed interface KeyPolicy permits KeyPolicy.SameKey, KeyPolicy.NoKey, KeyPolicy.ReusedKeyDifferentPayload {

    /** Longest key accepted; fits the column sizes of the targets under study. */
    int MAX_KEY_LENGTH = 63;

    /**
     * Every attempt for the intent carries the same key.
     *
     * @param key non-blank, at most {@value KeyPolicy#MAX_KEY_LENGTH} characters
     */
    record SameKey(String key) implements KeyPolicy {
        public SameKey {
            requireKey(key);
        }
    }

    /** Attempts carry no idempotency key. */
    record NoKey() implements KeyPolicy {}

    /**
     * The key of an earlier intent is reused with a different payload.
     *
     * @param key the reused key, with the same rules as {@link SameKey}
     * @param originalIntent the intent that first used the key
     */
    record ReusedKeyDifferentPayload(String key, IntentId originalIntent) implements KeyPolicy {
        public ReusedKeyDifferentPayload {
            requireKey(key);
            if (originalIntent == null) {
                throw new IllegalArgumentException("original intent must not be null");
            }
        }
    }

    private static void requireKey(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("key must not be blank");
        }
        if (key.length() > MAX_KEY_LENGTH) {
            throw new IllegalArgumentException("key longer than " + MAX_KEY_LENGTH + " characters");
        }
    }
}
