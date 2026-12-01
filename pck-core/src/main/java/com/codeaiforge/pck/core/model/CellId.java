/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.model;

import java.util.regex.Pattern;

/**
 * Identifies one cell of the experiment matrix (target, database, replicas), in lower-case kebab form, for example
 * {@code fineract-postgres-r3}.
 *
 * @param value the identifier
 */
public record CellId(String value) {

    private static final Pattern FORMAT = Pattern.compile("^[a-z0-9]+(-[a-z0-9]+)*$");

    public CellId {
        if (value == null || !FORMAT.matcher(value).matches()) {
            throw new IllegalArgumentException("invalid cell id: " + value);
        }
    }
}
