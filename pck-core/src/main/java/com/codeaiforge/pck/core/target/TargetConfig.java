/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.target;

import java.util.Map;

/**
 * How to start or attach to a target.
 *
 * @param target the adapter name, for example {@code reference}
 * @param environment where the target runs; must be explicit
 * @param properties adapter-specific settings; copied
 */
public record TargetConfig(String target, Environment environment, Map<String, String> properties) {

    public TargetConfig {
        if (target == null || target.isBlank()) {
            throw new IllegalArgumentException("target must not be blank");
        }
        if (environment == null) {
            throw new IllegalArgumentException("environment must be stated explicitly");
        }
        if (properties == null) {
            throw new IllegalArgumentException("properties must not be null");
        }
        properties = Map.copyOf(properties);
    }
}
