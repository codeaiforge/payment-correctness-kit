/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.target;

import com.codeaiforge.pck.core.model.AttemptOutcome;
import com.codeaiforge.pck.core.model.KeyPolicy;
import com.codeaiforge.pck.core.model.Operation;
import java.net.URI;
import java.time.Duration;

/**
 * Sends an operation inside a batch that the target runs in one enclosing transaction, so a failure rolls the whole
 * batch back (F1-S7, ADR-0021).
 */
public interface Batch {

    /**
     * Sends one batch holding {@code operation} as its only request. The outcome is what the target answered for that
     * request, which may differ from the status of the batch envelope; it is recorded, never used as a verdict.
     *
     * @param endpoint where to send: the target's base URI, or a fault proxy in front of it
     * @param timeout the client timeout for this attempt
     */
    AttemptOutcome send(URI endpoint, Operation operation, KeyPolicy keyPolicy, Duration timeout);
}
