/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.seed;

import com.codeaiforge.pck.core.model.CellId;
import com.codeaiforge.pck.core.model.ScenarioId;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Derives each trial's seed, so any trial can be rerun from its scenario, cell and index alone. */
public final class Seeds {

    private Seeds() {}

    /**
     * @return the first 8 bytes, as a big-endian signed long, of SHA-256 over the UTF-8 string
     *     {@code "<scenario>|<cell>|<runIndex>"}
     * @throws IllegalArgumentException if {@code runIndex < 0}
     */
    public static long derive(ScenarioId scenario, CellId cell, int runIndex) {
        if (runIndex < 0) {
            throw new IllegalArgumentException("run index must be >= 0: " + runIndex);
        }
        String input = scenario.value() + "|" + cell.value() + "|" + runIndex;
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
            return ByteBuffer.wrap(hash).getLong(); // big-endian by default
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required of every Java platform", e);
        }
    }
}
