/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.reference;

import com.codeaiforge.pck.core.model.Operation;
import com.codeaiforge.pck.core.target.CrashPoint;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;

/**
 * Kills the reference service after it claimed an idempotency key and before its payment commits (ADR-0019).
 *
 * <p>The service claims the key and saves the payment in one transaction, so no claim is ever committed on its own.
 * The window is a {@code SHARE} lock on the {@code payment} table, held on an admin connection the adapter owns: the
 * service inserts its claim into {@code idempotency_key}, then blocks on its payment insert, so nothing commits. The
 * claim is that session: blocked by the window, holding a row-exclusive lock on {@code idempotency_key}, which only an
 * insert there takes. It is read from {@code pg_stat_activity} and {@code pg_locks} on the admin connection, since a
 * read-only role cannot see other sessions; it is only read, and decides no verdict.
 */
final class ReferenceCrashPoint implements CrashPoint {

    static final String CLAIMANT_SQL = """
            SELECT a.pid FROM pg_stat_activity a
             WHERE pg_backend_pid() = ANY(pg_blocking_pids(a.pid))
               AND EXISTS (SELECT 1 FROM pg_locks l JOIN pg_class c ON c.oid = l.relation
                            WHERE l.pid = a.pid AND c.relname = 'idempotency_key' AND l.mode = 'RowExclusiveLock'
                              AND l.granted)""";

    private static final Duration READ_INTERVAL = Duration.ofMillis(10);

    private final ReferenceTarget target;

    ReferenceCrashPoint(ReferenceTarget target) {
        this.target = target;
    }

    @Override
    public Hold hold(Operation operation) {
        Connection connection = null;
        try {
            connection = target.adminConnection();
            connection.setAutoCommit(false);
            try (Statement s = connection.createStatement()) {
                s.execute("LOCK TABLE payment IN SHARE MODE");
            }
            return new ReferenceHold(connection);
        } catch (SQLException e) {
            closeQuietly(connection);
            throw new IllegalStateException("could not hold the payment table", e);
        }
    }

    private final class ReferenceHold implements Hold {

        private final Connection connection;
        private boolean claimed;

        ReferenceHold(Connection connection) {
            this.connection = connection;
        }

        // Polled like the commit signal: the claim is a database state, waited for until it appears or time runs out.
        @Override
        public boolean awaitClaim(Duration timeout) throws InterruptedException {
            long deadline = System.nanoTime() + timeout.toNanos();
            try (PreparedStatement s = connection.prepareStatement(CLAIMANT_SQL)) {
                while (true) {
                    try (ResultSet rs = s.executeQuery()) {
                        if (rs.next()) {
                            claimed = true;
                            return true;
                        }
                    }
                    if (System.nanoTime() > deadline) {
                        return false;
                    }
                    Thread.sleep(READ_INTERVAL);
                }
            } catch (SQLException e) {
                throw new IllegalStateException("could not read the claiming session", e);
            }
        }

        @Override
        public void killClaimant() {
            if (!claimed) {
                throw new IllegalStateException("no claim observed: nothing to kill");
            }
            target.killAndRestartService();
        }

        @Override
        public void close() {
            closeQuietly(connection);
        }
    }

    // Rolls back the window's transaction, which only locked; the dead session then never commits.
    private static void closeQuietly(Connection connection) {
        if (connection == null) {
            return;
        }
        try (connection) {
            connection.rollback();
        } catch (SQLException e) {
            // The connection is gone with its lock; nothing is left to release.
        }
    }
}
