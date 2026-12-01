/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.oracle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.codeaiforge.pck.core.model.AccountRef;
import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.model.Money;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Testcontainers(disabledWithoutDocker = true)
class JdbcLedgerOracleIT {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:19.0-alpine");

    static final IntentId NONE = new IntentId(UUID.fromString("00000000-0000-4000-8000-000000000000"));
    static final IntentId ONCE = new IntentId(UUID.fromString("00000000-0000-4000-8000-000000000001"));
    static final IntentId TWICE = new IntentId(UUID.fromString("00000000-0000-4000-8000-000000000002"));

    static final String EXECUTIONS = "SELECT intent_id, count(*) AS executions FROM ledger_entries GROUP BY intent_id";
    static final String BALANCES = "SELECT account_id, balance, currency FROM accounts";

    static PGSimpleDataSource dataSource;

    @BeforeAll
    static void createLedger() throws SQLException {
        dataSource = new PGSimpleDataSource();
        dataSource.setUrl(POSTGRES.getJdbcUrl());
        dataSource.setUser(POSTGRES.getUsername());
        dataSource.setPassword(POSTGRES.getPassword());
        try (Connection c = dataSource.getConnection();
                Statement s = c.createStatement()) {
            s.execute("CREATE TABLE ledger_entries (intent_id uuid NOT NULL, amount numeric(19, 6) NOT NULL)");
            s.execute("CREATE TABLE accounts (account_id text PRIMARY KEY, balance numeric(19, 6), currency char(3))");
            s.execute("INSERT INTO ledger_entries VALUES ('" + ONCE.value() + "', 10), ('" + TWICE.value()
                    + "', 10), ('" + TWICE.value() + "', 10)");
            s.execute("INSERT INTO accounts VALUES ('acc-1', 30.000000, 'EUR')");
        }
    }

    @Test
    void countsExecutionsPerIntentWithMissingAsZero() {
        JdbcLedgerOracle oracle = new JdbcLedgerOracle(dataSource, EXECUTIONS, BALANCES);
        assertThat(oracle.executions(List.of(NONE, ONCE, TWICE))).isEqualTo(Map.of(NONE, 0, ONCE, 1, TWICE, 2));
    }

    @Test
    void readsBalancesAtTheCurrencyScale() {
        JdbcLedgerOracle oracle = new JdbcLedgerOracle(dataSource, EXECUTIONS, BALANCES);
        assertThat(oracle.balances())
                .isEqualTo(Map.of(
                        new AccountRef("acc-1"), new Money(new BigDecimal("30.00"), Currency.getInstance("EUR"))));
    }

    @Test
    void rejectsWritingQueryAtConstruction() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new JdbcLedgerOracle(
                        dataSource, "INSERT INTO ledger_entries VALUES (gen_random_uuid(), 1)", BALANCES));
    }

    @Test
    void databaseRefusesWriteHiddenInCte() throws SQLException {
        // Passes the syntactic check; the read-only transaction must stop it.
        String sneaky = "WITH d AS (DELETE FROM ledger_entries RETURNING intent_id)"
                + " SELECT intent_id, 1 AS executions FROM d";
        JdbcLedgerOracle oracle = new JdbcLedgerOracle(dataSource, sneaky, BALANCES);
        assertThatIllegalStateException()
                .isThrownBy(() -> oracle.executions(List.of(ONCE)))
                .withMessageContaining("read-only");
        try (Connection c = dataSource.getConnection();
                Statement s = c.createStatement();
                var rs = s.executeQuery("SELECT count(*) FROM ledger_entries")) {
            rs.next();
            assertThat(rs.getInt(1)).isEqualTo(3);
        }
    }
}
