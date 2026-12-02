/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.fineract;

import com.codeaiforge.pck.core.model.Operation;
import com.codeaiforge.pck.core.target.CrashPoint;
import com.codeaiforge.pck.oracle.JdbcCommitSignal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.testcontainers.containers.GenericContainer;

/**
 * Kills the Fineract replica that claimed an operation, between the claim and the outcome (ADR-0018).
 *
 * <ul>
 *   <li><b>Window.</b> Before the attempt, a lock on the operation's account row ({@code SELECT … FOR UPDATE}) on an
 *       admin connection: Fineract commits its claim, then its business transaction blocks on the row, so the outcome
 *       cannot commit. The oracle's read-only connection is never used for it.
 *   <li><b>Trigger.</b> The claim: a command row at status 4 ({@code UNDER_PROCESSING}) whose stored request carries
 *       the intent id, read on the oracle's read-only connection (ADR-0015).
 *   <li><b>Claimant.</b> The replica whose database session waits on that lock, found by the session's client address.
 *   <li><b>Kill.</b> SIGKILL, then the same container is started again. The dead client never sends its commit, so its
 *       transaction is rolled back once the lock is released.
 * </ul>
 */
final class FineractCrashPoint implements CrashPoint {

    static final String CLAIMED_SQL = "SELECT 1 FROM m_portfolio_command_source"
            + " WHERE status = 4 AND command_as_json LIKE CONCAT('%', ?, '%')";

    private static final Duration CLAIM_READ_INTERVAL = Duration.ofMillis(10);
    // InnoDB refreshes its lock-wait views only after 100 ms without a read: polled faster, they never change.
    private static final Duration BLOCK_READ_INTERVAL = Duration.ofMillis(200);
    private static final Duration BLOCK_TIMEOUT = Duration.ofSeconds(10);

    private final FineractTarget target;

    FineractCrashPoint(FineractTarget target) {
        this.target = target;
    }

    @Override
    public Hold hold(Operation operation) {
        String account = operation.account().value();
        String lock;
        if (account.startsWith("loan-")) {
            lock = "SELECT id FROM m_loan WHERE id = ? FOR UPDATE";
        } else if (account.startsWith("savings-")) {
            // A transfer's source: Fineract updates it first.
            lock = "SELECT id FROM m_savings_account WHERE id = ? FOR UPDATE";
        } else {
            throw new IllegalArgumentException("not a Fineract account: " + account);
        }
        long id = Long.parseLong(account.substring(account.indexOf('-') + 1));
        Connection connection = null;
        try {
            connection = target.adminConnection();
            connection.setAutoCommit(false);
            try (PreparedStatement s = connection.prepareStatement(lock)) {
                s.setLong(1, id);
                try (ResultSet rs = s.executeQuery()) {
                    if (!rs.next()) {
                        throw new IllegalStateException("no " + account + " to hold");
                    }
                }
            }
            return new FineractHold(connection, operation);
        } catch (SQLException | RuntimeException e) {
            closeQuietly(connection);
            throw e instanceof RuntimeException r ? r : new IllegalStateException("could not hold " + account, e);
        }
    }

    private final class FineractHold implements Hold {

        private final Connection connection;
        private final Operation operation;

        FineractHold(Connection connection, Operation operation) {
            this.connection = connection;
            this.operation = operation;
        }

        @Override
        public boolean awaitClaim(Duration timeout) throws InterruptedException {
            return new JdbcCommitSignal(target.readOnlyDataSource(), CLAIMED_SQL, CLAIM_READ_INTERVAL)
                    .awaitCommit(operation.intentId(), timeout);
        }

        @Override
        public void killClaimant() {
            List<String> waiting = blockedSessions();
            if (waiting.size() != 1) {
                throw new IllegalStateException(
                        "expected one session waiting on the held account, found " + waiting.size());
            }
            GenericContainer<?> claimant = target.replicaAt(waiting.getFirst())
                    .orElseThrow(() -> new IllegalStateException(
                            "no replica at " + waiting.getFirst() + ", the address of the claiming session"));
            target.killAndRestart(claimant);
        }

        @Override
        public void close() {
            closeQuietly(connection);
        }

        // After its claim, Fineract does other work before it reaches the account row. The claimant is the session
        // that then waits on this hold's lock: waited for as a database event, polled.
        private List<String> blockedSessions() {
            long deadline = System.nanoTime() + BLOCK_TIMEOUT.toNanos();
            try (PreparedStatement s =
                    connection.prepareStatement(target.database().blockedClientsSql())) {
                while (true) {
                    List<String> waiting = new ArrayList<>();
                    try (ResultSet rs = s.executeQuery()) {
                        while (rs.next()) {
                            waiting.add(rs.getString(1));
                        }
                    }
                    if (!waiting.isEmpty() || System.nanoTime() > deadline) {
                        return waiting;
                    }
                    Thread.sleep(BLOCK_READ_INTERVAL);
                }
            } catch (SQLException e) {
                throw new IllegalStateException("could not find the claiming session", e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted while waiting for the claiming session", e);
            }
        }
    }

    // Rolls back the lock's transaction, which only read; nothing of the target's is changed by the hold.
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
