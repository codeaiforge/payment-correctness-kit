/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.target;

import com.codeaiforge.pck.core.model.Operation;

/**
 * Makes an operation fail with an error the target itself treats as recoverable, through the target's own API, and
 * lets it succeed again afterwards (F1-S8, ADR-0023). No delay is involved: the failure is a state of the target.
 */
public interface RecoverableFailure {

    /**
     * Puts the target in a state where {@code operation} fails with a recoverable error, until the result is closed.
     *
     * @param operation the trial's operation, not yet sent
     */
    Armed arm(Operation operation);

    /** The armed failure; closing it restores the state, so the operation can succeed. */
    interface Armed extends AutoCloseable {
        @Override
        void close();
    }
}
