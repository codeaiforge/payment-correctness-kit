/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.model;

import java.time.Instant;

/**
 * An operation as recorded in the intent log, before its first attempt.
 *
 * @param operation the operation
 * @param keyPolicy how its attempts use an idempotency key
 * @param loggedAt when it was logged, from the injected clock
 */
public record Intent(Operation operation, KeyPolicy keyPolicy, Instant loggedAt) {

    public Intent {
        if (operation == null || keyPolicy == null || loggedAt == null) {
            throw new IllegalArgumentException("intent fields must not be null");
        }
    }

    /** @return the operation's intent id */
    public IntentId intentId() {
        return operation.intentId();
    }
}
