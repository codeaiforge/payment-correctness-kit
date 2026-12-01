/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.target;

/** Where a target runs. The kit refuses {@link #PRODUCTION} (invariant 7). */
public enum Environment {
    TEST,
    STAGING,
    PRODUCTION
}
