/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.oracle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.versions.VersionsLock;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mariadb.jdbc.MariaDbDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * The oracle and the commit signal on MariaDB, the study's second database (#16): a write the syntactic check cannot
 * see is refused by the read-only transaction, as on PostgreSQL, and a commit made while the signal waits is seen under
 * MariaDB's default REPEATABLE READ. The user is the container's root, so only the transaction stops the write.
 */
@Testcontainers(disabledWithoutDocker = true)
class MariaDbReadOnlyIT {

    @Container
    static final MariaDBContainer MARIADB = new MariaDBContainer(
            DockerImageName.parse(VersionsLock.image("fineract-mariadb")).asCompatibleSubstituteFor("mariadb"));

    static final IntentId ONCE = new IntentId(UUID.fromString("00000000-0000-4000-8000-000000000001"));
    static final String BALANCES = "SELECT account_id, balance, currency FROM accounts";
    static final String COMMITTED = "SELECT 1 FROM ledger_entries WHERE intent_id = ?";

    static MariaDbDataSource dataSource;

    @BeforeAll
    static void createLedger() throws SQLException {
        dataSource = new MariaDbDataSource(MARIADB.getJdbcUrl());
        dataSource.setUser("root");
        dataSource.setPassword(MARIADB.getPassword());
        try (Connection c = dataSource.getConnection();
                Statement s = c.createStatement()) {
            s.execute("CREATE TABLE ledger_entries (intent_id char(36) NOT NULL, amount decimal(19, 6) NOT NULL)");
            s.execute(
                    "CREATE TABLE accounts (account_id varchar(64) PRIMARY KEY, balance decimal(19, 6), currency char(3))");
            s.execute("INSERT INTO ledger_entries VALUES ('" + ONCE.value() + "', 10)");
            // A SELECT that writes: MariaDB has no DML in a CTE, but a function may modify data.
            s.execute("CREATE FUNCTION wipe() RETURNS INT MODIFIES SQL DATA BEGIN DELETE FROM ledger_entries; RETURN 1;"
                    + " END");
        }
    }

    static int rows() throws SQLException {
        try (Connection c = dataSource.getConnection();
                Statement s = c.createStatement();
                var rs = s.executeQuery("SELECT count(*) FROM ledger_entries")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    @Test
    void countsExecutions() {
        JdbcLedgerOracle oracle = new JdbcLedgerOracle(
                dataSource,
                "SELECT intent_id, count(*) AS executions FROM ledger_entries GROUP BY intent_id",
                BALANCES);
        assertThat(oracle.executions(List.of(ONCE))).isEqualTo(Map.of(ONCE, 1));
    }

    @Test
    void databaseRefusesAWriteHiddenInAFunction() throws SQLException {
        JdbcLedgerOracle oracle = new JdbcLedgerOracle(
                dataSource, "SELECT intent_id, wipe() AS executions FROM ledger_entries", BALANCES);
        assertThatIllegalStateException()
                .isThrownBy(() -> oracle.executions(List.of(ONCE)))
                .withMessageContaining("READ ONLY transaction");
        assertThat(rows()).as("nothing was deleted").isEqualTo(1);
    }

    @Test
    void commitSignalRefusesAWriteHiddenInAFunction() throws SQLException {
        JdbcCommitSignal signal = new JdbcCommitSignal(
                dataSource, "SELECT wipe() FROM ledger_entries WHERE intent_id <> ?", Duration.ofMillis(5));
        assertThatIllegalStateException()
                .isThrownBy(() -> signal.awaitCommit(ONCE, Duration.ZERO))
                .withMessageContaining("READ ONLY transaction");
        assertThat(rows()).as("nothing was deleted").isEqualTo(1);
    }

    @Test
    void commitSignalSeesACommitMadeWhileItWaits() throws Exception {
        IntentId later = new IntentId(UUID.randomUUID());
        JdbcCommitSignal signal = new JdbcCommitSignal(dataSource, COMMITTED, Duration.ofMillis(5));
        CompletableFuture<Boolean> waiting = CompletableFuture.supplyAsync(() -> {
            try {
                return signal.awaitCommit(later, Duration.ofSeconds(10));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        });
        Thread.sleep(200); // ponytail: let the signal read at least once first, so its snapshot predates the commit
        try (Connection c = dataSource.getConnection();
                Statement s = c.createStatement()) {
            s.execute("INSERT INTO ledger_entries VALUES ('" + later.value() + "', 10)");
        }
        assertThat(waiting.get()).isTrue();
        try (Connection c = dataSource.getConnection();
                Statement s = c.createStatement()) {
            s.execute("DELETE FROM ledger_entries WHERE intent_id = '" + later.value() + "'");
        }
    }
}
