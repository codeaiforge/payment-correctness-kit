/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.model;

import java.util.regex.Pattern;

/**
 * A stable scenario identifier: {@code C0} or {@code F<family>-S<number>}, for example {@code F1-S2}. IDs are never
 * reused for a different scenario.
 *
 * @param value the identifier
 */
public record ScenarioId(String value) {

    private static final Pattern FORMAT = Pattern.compile("^(C0|F[1-9]-S[1-9][0-9]*)$");

    public ScenarioId {
        if (value == null || !FORMAT.matcher(value).matches()) {
            throw new IllegalArgumentException("invalid scenario id: " + value);
        }
    }
}
