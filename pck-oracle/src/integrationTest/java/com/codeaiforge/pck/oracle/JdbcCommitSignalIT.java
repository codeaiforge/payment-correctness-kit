/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.oracle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.codeaiforge.pck.core.model.IntentId;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Testcontainers(disabledWithoutDocker = true)
class JdbcCommitSignalIT {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:19.0-alpine");

    static final String COMMITTED = "SELECT 1 FROM orders WHERE reference = ?";
    static final Duration INTERVAL = Duration.ofMillis(5);

    static PGSimpleDataSource dataSource;

    @BeforeAll
    static void createTable() throws SQLException {
        dataSource = new PGSimpleDataSource();
        dataSource.setUrl(POSTGRES.getJdbcUrl());
        dataSource.setUser(POSTGRES.getUsername());
        dataSource.setPassword(POSTGRES.getPassword());
        try (Connection c = dataSource.getConnection();
                Statement s = c.createStatement()) {
            s.execute("CREATE TABLE orders (reference text NOT NULL)");
        }
    }

    static IntentId newIntent() {
        return new IntentId(
                UUID.nameUUIDFromBytes(String.valueOf(System.nanoTime()).getBytes()));
    }

    static void insert(Connection c, IntentId id) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.execute("INSERT INTO orders VALUES ('" + id.value() + "')");
        }
    }

    @Test
    void seesARowCommittedBefore() throws Exception {
        IntentId id = newIntent();
        try (Connection c = dataSource.getConnection()) {
            insert(c, id);
        }
        assertThat(new JdbcCommitSignal(dataSource, COMMITTED, INTERVAL).awaitCommit(id, Duration.ofSeconds(1)))
                .isTrue();
    }

    @Test
    void seesACommitThatHappensWhileWaiting() throws Exception {
        IntentId id = newIntent();
        JdbcCommitSignal signal = new JdbcCommitSignal(dataSource, COMMITTED, INTERVAL);
        CompletableFuture<Boolean> waiting = CompletableFuture.supplyAsync(() -> {
            try {
                return signal.awaitCommit(id, Duration.ofSeconds(10));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        });
        try (Connection c = dataSource.getConnection()) {
            insert(c, id);
        }
        assertThat(waiting.get()).isTrue();
    }

    @Test
    void neverSeesAnUncommittedRow() throws Exception {
        IntentId id = newIntent();
        try (Connection c = dataSource.getConnection()) {
            c.setAutoCommit(false);
            insert(c, id);
            assertThat(new JdbcCommitSignal(dataSource, COMMITTED, INTERVAL).awaitCommit(id, Duration.ofMillis(200)))
                    .isFalse();
            c.rollback();
        }
    }

    @Test
    void timesOutWithoutARow() throws Exception {
        assertThat(new JdbcCommitSignal(dataSource, COMMITTED, INTERVAL).awaitCommit(newIntent(), Duration.ZERO))
                .isFalse();
    }

    @Test
    void rejectsWritingQueriesAndMissingParameter() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new JdbcCommitSignal(dataSource, "DELETE FROM orders WHERE reference = ?", INTERVAL));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new JdbcCommitSignal(dataSource, "SELECT 1 FROM orders", INTERVAL));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new JdbcCommitSignal(dataSource, COMMITTED, Duration.ZERO));
    }

    @Test
    void databaseRefusesWriteHiddenInCte() throws Exception {
        String sneaky = "WITH d AS (DELETE FROM orders WHERE reference <> ? RETURNING 1) SELECT 1 FROM d";
        assertThatIllegalStateException()
                .isThrownBy(() ->
                        new JdbcCommitSignal(dataSource, sneaky, INTERVAL).awaitCommit(newIntent(), Duration.ZERO))
                .withMessageContaining("read-only");
    }
}
