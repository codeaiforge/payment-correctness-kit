/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.target;

import com.codeaiforge.pck.core.model.Operation;
import java.time.Duration;

/**
 * Kills the target's process after it claimed an operation and before it recorded the outcome, then restarts it
 * (F1-S6, ADR-0018). The kill fires on the target's claim signal, never on a delay (invariant 4).
 */
public interface CrashPoint {

    /**
     * Holds the target's processing of {@code operation} between its claim and its outcome, until the hold is closed.
     * Call it before the attempt is sent.
     *
     * @param operation the operation about to be attempted
     * @return the hold, to be closed in any case
     */
    Hold hold(Operation operation);

    /** One held operation. */
    interface Hold extends AutoCloseable {

        /**
         * @return true once the target has claimed the operation, within the timeout; its outcome is still held back
         * @throws InterruptedException if interrupted while waiting
         */
        boolean awaitClaim(Duration timeout) throws InterruptedException;

        /**
         * Kills the process that claimed the operation, and only that one, restarts it from the same image, and
         * returns once it serves traffic again.
         *
         * @throws IllegalStateException if no process holds the claim
         */
        void killClaimant();

        /** Releases the hold. Safe to call after {@link #killClaimant()} or without it. */
        @Override
        void close();
    }
}
