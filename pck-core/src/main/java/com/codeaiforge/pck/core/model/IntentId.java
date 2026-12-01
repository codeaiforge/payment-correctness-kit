/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.model;

import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * Identifies one business operation the client intends to execute exactly once.
 *
 * @param value the identifier; never null
 */
public record IntentId(UUID value) {

    public IntentId {
        if (value == null) {
            throw new IllegalArgumentException("intent id must not be null");
        }
    }

    /**
     * Builds a version-4-format UUID from a seeded generator, so a run with the same seed produces the same
     * identifiers.
     *
     * @param rng the seeded source; never {@code UUID.randomUUID()}
     * @return a new identifier
     */
    public static IntentId random(RandomGenerator rng) {
        long msb = (rng.nextLong() & ~0xF000L) | 0x4000L;
        long lsb = (rng.nextLong() & 0x3FFFFFFFFFFFFFFFL) | 0x8000000000000000L;
        return new IntentId(new UUID(msb, lsb));
    }
}
