/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.target;

/**
 * Refuses any target not explicitly marked {@link Environment#TEST} or {@link Environment#STAGING}. Every code path
 * that starts a target calls it first (invariant 7). Do not weaken it.
 */
public final class EnvironmentGuard {

    private EnvironmentGuard() {}

    /**
     * @param config the target about to be started
     * @throws IllegalStateException unless the environment is TEST or STAGING
     */
    public static void requireNonProduction(TargetConfig config) {
        Environment env = config == null ? null : config.environment();
        if (env != Environment.TEST && env != Environment.STAGING) {
            throw new IllegalStateException(
                    "refusing to run against environment " + env + ": only TEST or STAGING targets are allowed");
        }
    }
}
