/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.oracle;

import com.codeaiforge.pck.core.model.AccountRef;
import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.model.Money;
import com.codeaiforge.pck.core.sql.ReadOnlySql;
import com.codeaiforge.pck.core.target.LedgerOracle;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Collection;
import java.util.Currency;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import javax.sql.DataSource;

/**
 * A {@link LedgerOracle} over the target's database, on its own read-only connection (invariant 1).
 *
 * <p>Each query runs in a read-only transaction that is rolled back afterwards. Auto-commit is switched off because
 * some drivers (PostgreSQL's default {@code readOnlyMode=transaction}) ignore {@code setReadOnly(true)} in auto-commit
 * mode; inside a transaction the database itself refuses any write, including one hidden in a CTE.
 *
 * <p>Query contracts:
 *
 * <ul>
 *   <li>{@code executionsSql}: columns {@code intent_id} (UUID or text) and {@code executions} (integer). Rows for
 *       intents not asked about are ignored; several rows for one intent are summed.
 *   <li>{@code balancesSql}: columns {@code account_id} (text), {@code balance} (decimal) and {@code currency} (ISO
 *       4217 code). A balance with more fraction digits than its currency's minor unit is an error, not rounded.
 * </ul>
 */
public final class JdbcLedgerOracle implements LedgerOracle {

    private final DataSource dataSource;
    private final String executionsSql;
    private final String balancesSql;

    /**
     * @throws IllegalArgumentException if either query is not a single SELECT or WITH statement
     */
    public JdbcLedgerOracle(DataSource dataSource, String executionsSql, String balancesSql) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
        this.executionsSql = ReadOnlySql.require(executionsSql);
        this.balancesSql = ReadOnlySql.require(balancesSql);
    }

    @Override
    public Map<IntentId, Integer> executions(Collection<IntentId> ids) {
        Map<String, IntentId> wanted = new HashMap<>();
        Map<IntentId, Integer> counts = new LinkedHashMap<>();
        for (IntentId id : ids) {
            wanted.put(id.value().toString(), id);
            counts.put(id, 0);
        }
        query(executionsSql, rs -> {
            String raw = rs.getString("intent_id");
            IntentId id = raw == null ? null : wanted.get(raw.strip().toLowerCase(Locale.ROOT));
            if (id != null) {
                counts.merge(id, rs.getInt("executions"), Integer::sum);
            }
        });
        return counts;
    }

    @Override
    public Map<AccountRef, Money> balances() {
        Map<AccountRef, Money> balances = new LinkedHashMap<>();
        query(balancesSql, rs -> {
            Currency currency = Currency.getInstance(rs.getString("currency").strip());
            BigDecimal balance = rs.getBigDecimal("balance");
            try {
                balance = balance.setScale(currency.getDefaultFractionDigits(), RoundingMode.UNNECESSARY);
            } catch (ArithmeticException e) {
                throw new IllegalStateException(
                        "balance " + balance + " has more fraction digits than " + currency + " allows", e);
            }
            balances.put(new AccountRef(rs.getString("account_id")), new Money(balance, currency));
        });
        return balances;
    }

    private interface RowReader {
        void read(ResultSet rs) throws SQLException;
    }

    private void query(String sql, RowReader reader) {
        try (Connection c = dataSource.getConnection()) {
            c.setReadOnly(true);
            c.setAutoCommit(false);
            try (Statement s = c.createStatement();
                    ResultSet rs = s.executeQuery(sql)) {
                while (rs.next()) {
                    reader.read(rs);
                }
            } finally {
                c.rollback();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("oracle query failed: " + e.getMessage(), e);
        }
    }
}
