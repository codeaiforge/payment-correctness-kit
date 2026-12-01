/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.oracle;

import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.sql.ReadOnlySql;
import com.codeaiforge.pck.core.target.CommitSignal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;

/**
 * A {@link CommitSignal} that reads the target's database: an intent has committed once a read-only query, with the
 * intent id as its one parameter, returns a row (ADR-0002, ADR-0007).
 *
 * <p>A row visible to this separate connection has been committed, so the signal never fires early. Each read runs in
 * its own read-only transaction, rolled back after it, so databases that keep a snapshot per transaction (MariaDB's
 * default REPEATABLE READ) still see later commits. The pause between reads only decides how soon a commit is
 * noticed; faults never depend on it (invariant 4).
 */
public final class JdbcCommitSignal implements CommitSignal {

    private final DataSource dataSource;
    private final String committedSql;
    private final Duration interval;

    /**
     * @param dataSource the target's database; used read-only
     * @param committedSql a single SELECT or WITH query with exactly one {@code ?}, bound to the intent id as text,
     *     that returns a row once the intent has committed
     * @param interval pause between two reads, {@code > 0}
     * @throws IllegalArgumentException if the query is not read-only or does not have exactly one parameter
     */
    public JdbcCommitSignal(DataSource dataSource, String committedSql, Duration interval) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
        this.committedSql = ReadOnlySql.require(committedSql);
        if (committedSql.chars().filter(c -> c == '?').count() != 1) {
            throw new IllegalArgumentException("the query must have exactly one parameter, the intent id");
        }
        if (interval == null || interval.isNegative() || interval.isZero()) {
            throw new IllegalArgumentException("interval must be > 0: " + interval);
        }
        this.interval = interval;
    }

    @Override
    public boolean awaitCommit(IntentId id, Duration timeout) throws InterruptedException {
        Objects.requireNonNull(id, "id must not be null");
        long deadline = System.nanoTime() + timeout.toNanos();
        try (Connection c = dataSource.getConnection()) {
            c.setReadOnly(true);
            c.setAutoCommit(false);
            try (PreparedStatement s = c.prepareStatement(committedSql)) {
                s.setString(1, id.value().toString());
                while (true) {
                    if (committed(c, s)) {
                        return true;
                    }
                    long remaining = deadline - System.nanoTime();
                    if (remaining <= 0) {
                        return false;
                    }
                    TimeUnit.NANOSECONDS.sleep(Math.min(remaining, interval.toNanos()));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("commit signal query failed: " + e.getMessage(), e);
        }
    }

    private static boolean committed(Connection c, PreparedStatement s) throws SQLException {
        try (ResultSet rs = s.executeQuery()) {
            return rs.next();
        } finally {
            c.rollback();
        }
    }
}
