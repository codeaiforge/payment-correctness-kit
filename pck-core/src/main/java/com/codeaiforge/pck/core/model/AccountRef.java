/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.model;

/**
 * Refers to an account in the system under test, in that system's own notation.
 *
 * @param value the account reference; never blank
 */
public record AccountRef(String value) {

    public AccountRef {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("account reference must not be blank");
        }
    }
}
