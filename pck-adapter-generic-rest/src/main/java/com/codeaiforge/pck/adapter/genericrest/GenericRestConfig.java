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
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Currency;

/**
 * A REST target described in YAML, as in the README's "Testing your own system". Unknown keys are refused, so a typo
 * fails at load rather than silently using a default. The cell is named after the file (ADR-0028), so the YAML has no
 * name of its own.
 *
 * @param start how to bring it up or reach it
 * @param operation how to submit one business operation
 * @param oracle where and how to read the ledger
 */
public record GenericRestConfig(Start start, OperationTemplate operation, Oracle oracle) {

    public GenericRestConfig {
        requirePresent("start", start);
        requirePresent("operation", operation);
        requirePresent("oracle", oracle);
        if (start.compose() != null && (oracle.service() == null || oracle.port() == null)) {
            throw new IllegalArgumentException("oracle.service and oracle.port are required with start.compose");
        }
    }

    /**
     * Exactly one of a Compose file to start (ADR-0026), or the URL of a running environment.
     *
     * @param compose path to a Compose file, relative to the YAML file
     * @param service with {@code compose}: the service that receives attempts
     * @param port with {@code compose}: its container port, published by the Compose file
     * @param url base URL of an existing environment
     */
    public record Start(String compose, String service, Integer port, String url) {
        public Start {
            if (isBlank(compose) == isBlank(url)) {
                throw new IllegalArgumentException("start: exactly one of compose or url is required");
            }
            if (!isBlank(compose)) {
                requireText("start.service", service);
                requirePresent("start.port", port);
            }
        }
    }

    /**
     * One business operation. The body takes the placeholders {@code {{intent_id}}}, {@code {{amount}}} (for example
     * {@code 1.00}), {@code {{amount_minor}}} (in the currency's minor unit, {@code 100}), {@code {{currency}}}, {@code
     * {{account}}} and {@code {{counterparty}}}.
     *
     * @param method HTTP method
     * @param path request path
     * @param idempotencyHeader header that carries the idempotency key
     * @param replayedHeader optional: a header the target sets to {@code true} on an answer served from its idempotency
     *     store; recorded as {@code 200-replayed}, never used as a verdict
     * @param account the account every operation debits, or credits without a counterparty
     * @param counterparty optional: the account a transfer credits
     * @param amount the amount of every operation, for example {@code "1.00"}
     * @param currency its ISO 4217 code
     * @param body request body template
     */
    public record OperationTemplate(
            String method,
            String path,
            String idempotencyHeader,
            String replayedHeader,
            String account,
            String counterparty,
            BigDecimal amount,
            String currency,
            String body) {
        public OperationTemplate {
            requireText("operation.method", method);
            requireText("operation.path", path);
            requireText("operation.idempotencyHeader", idempotencyHeader);
            requireText("operation.account", account);
            requirePresent("operation.amount", amount);
            requireText("operation.currency", currency);
            requireText("operation.body", body);
            if (amount.signum() <= 0) {
                throw new IllegalArgumentException("operation.amount must be > 0: " + amount);
            }
            try {
                Currency.getInstance(currency);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("operation.currency is not an ISO 4217 code: " + currency, e);
            }
        }
    }

    /**
     * The read-only ledger queries. Credentials come from the environment, never from this file.
     *
     * @param service with {@code start.compose}: the database's service
     * @param port with {@code start.compose}: its container port, published by the Compose file
     * @param datasource JDBC URL; with {@code start.compose}, {@code {{host}}} and {@code {{port}}} are replaced by the
     *     published address
     * @param executions executions per {@code intent_id}; must pass {@link ReadOnlySql#require}
     * @param balances {@code account_id}, {@code balance} and {@code currency} per account; must pass {@link
     *     ReadOnlySql#require}
     */
    public record Oracle(String service, Integer port, String datasource, String executions, String balances) {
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
