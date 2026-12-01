/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.target;

/** Switches a target's idempotency protection off for seeded-defect runs, and back on. */
public interface IdempotencyBypass {

    /** Disables the target's idempotency protection. */
    void enable();

    /** Restores the target's idempotency protection. */
    void disable();
}
