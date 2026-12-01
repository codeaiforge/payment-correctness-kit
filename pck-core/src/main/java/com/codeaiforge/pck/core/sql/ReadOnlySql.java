/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.sql;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * A first, syntactic check that a query only reads. The real guarantee is the oracle's read-only connection; this
 * catches configuration mistakes early, at construction.
 */
public final class ReadOnlySql {

    private static final Pattern LEADING_NOISE =
            Pattern.compile("\\A(?:\\s+|--[^\\n]*(?:\\n|\\z)|/\\*.*?\\*/)+", Pattern.DOTALL);
    private static final Pattern READ_START = Pattern.compile("\\A(?:select|with)\\b");

    private ReadOnlySql() {}

    /**
     * @param sql the query
     * @return {@code sql}, unchanged
     * @throws IllegalArgumentException unless, after leading whitespace and comments, it starts with {@code SELECT}
     *     or {@code WITH} and has no {@code ;} other than an optional trailing one
     */
    public static String require(String sql) {
        if (sql == null) {
            throw new IllegalArgumentException("sql must not be null");
        }
        String body = LEADING_NOISE.matcher(sql).replaceFirst("").strip();
        if (!READ_START.matcher(body.toLowerCase(Locale.ROOT)).find()) {
            throw new IllegalArgumentException("only SELECT or WITH queries are allowed");
        }
        String withoutTrailing = body.endsWith(";") ? body.substring(0, body.length() - 1) : body;
        if (withoutTrailing.indexOf(';') >= 0) {
            throw new IllegalArgumentException("only a single statement is allowed");
        }
        return sql;
    }
}
