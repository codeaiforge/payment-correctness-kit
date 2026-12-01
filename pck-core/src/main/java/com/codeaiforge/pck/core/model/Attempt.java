/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.model;

import java.time.Instant;

/**
 * One attempt to execute an intent. Created only through {@code AttemptGate}.
 *
 * @param intentId the intent attempted
 * @param attemptNumber 1 for the first attempt
 * @param sentAt when it was sent, from the injected clock
 * @param outcome what the client observed; never the verdict
 */
public record Attempt(IntentId intentId, int attemptNumber, Instant sentAt, AttemptOutcome outcome) {

    public Attempt {
        if (intentId == null || sentAt == null || outcome == null) {
            throw new IllegalArgumentException("attempt fields must not be null");
        }
        if (attemptNumber < 1) {
            throw new IllegalArgumentException("attempt number must be >= 1: " + attemptNumber);
        }
    }
}
