/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.genericrest;

import com.codeaiforge.pck.core.sql.ReadOnlySql;
import com.fasterxml.jackson.databind.DatabindException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A REST target described in YAML, as in the README's "Testing your own system". Unknown keys are refused, so a typo
 * fails at load rather than silently using a default.
 *
 * @param target the target's name
 * @param start how to bring it up or reach it
 * @param operation how to submit one business operation
 * @param oracle where and how to read the ledger
 */
public record GenericRestConfig(String target, Start start, OperationTemplate operation, Oracle oracle) {

    public GenericRestConfig {
        requireText("target", target);
        requirePresent("start", start);
        requirePresent("operation", operation);
        requirePresent("oracle", oracle);
    }

    /**
     * Exactly one of a Compose file to start, or the URL of a running environment.
     *
     * @param compose path to a Compose file
     * @param url base URL of an existing environment
     */
    public record Start(String compose, String url) {
        public Start {
            if (isBlank(compose) == isBlank(url)) {
                throw new IllegalArgumentException("start: exactly one of compose or url is required");
            }
        }
    }

    /**
     * One business operation, with {@code {{amount}}} and {@code {{intent_id}}} placeholders in the body.
     *
     * @param method HTTP method
     * @param path request path
     * @param idempotencyHeader header that carries the idempotency key
     * @param body request body template
     */
    public record OperationTemplate(String method, String path, String idempotencyHeader, String body) {
        public OperationTemplate {
            requireText("operation.method", method);
            requireText("operation.path", path);
            requireText("operation.idempotencyHeader", idempotencyHeader);
            requireText("operation.body", body);
        }
    }

    /**
     * The read-only ledger queries.
     *
     * @param datasource JDBC URL; credentials come from the environment, never from this file
     * @param executions executions per {@code intent_id}; must pass {@link ReadOnlySql#require}
     * @param balances balances per account; must pass {@link ReadOnlySql#require}
     */
    public record Oracle(String datasource, String executions, String balances) {
        public Oracle {
            requireText("oracle.datasource", datasource);
            requireText("oracle.executions", executions);
            requireText("oracle.balances", balances);
            try {
                ReadOnlySql.require(executions);
                ReadOnlySql.require(balances);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("oracle: " + e.getMessage(), e);
            }
        }
    }

    /**
     * @throws IllegalArgumentException if the YAML is malformed, has unknown keys, or fails validation
     * @throws IOException if the file cannot be read
     */
    public static GenericRestConfig load(Path file) throws IOException {
        try (Reader in = Files.newBufferedReader(file)) {
            return load(in);
        }
    }

    /**
     * @throws IllegalArgumentException if the YAML is malformed, has unknown keys, or fails validation
     * @throws IOException if the input cannot be read
     */
    public static GenericRestConfig load(Reader yaml) throws IOException {
        try {
            return new ObjectMapper(new YAMLFactory()).readValue(yaml, GenericRestConfig.class);
        } catch (DatabindException e) {
            // Surface our own validation message rather than Jackson's wrapper.
            for (Throwable t = e; t != null; t = t.getCause()) {
                if (t instanceof IllegalArgumentException iae) {
                    throw iae;
                }
            }
            throw new IllegalArgumentException("invalid target YAML: " + e.getOriginalMessage(), e);
        } catch (com.fasterxml.jackson.core.JacksonException e) {
            throw new IllegalArgumentException("invalid target YAML: " + e.getOriginalMessage(), e);
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static void requireText(String field, String value) {
        if (isBlank(value)) {
            throw new IllegalArgumentException(field + " is required");
        }
    }

    private static void requirePresent(String field, Object value) {
        if (value == null) {
            throw new IllegalArgumentException(field + " is required");
        }
    }
}
