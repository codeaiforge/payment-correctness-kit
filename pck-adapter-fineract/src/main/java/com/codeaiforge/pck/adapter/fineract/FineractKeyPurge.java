/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.fineract;

import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.target.KeyPurge;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;

/**
 * Purges Fineract's processed commands through its own job (ADR-0020): the "Purge Processed Commands" job, its
 * threshold set to 0 days through the configuration API, run on demand. Waits until the intent's command row is gone,
 * read on the oracle's read-only connection.
 */
final class FineractKeyPurge implements KeyPurge {

    static final String RECORDED_SQL =
            "SELECT 1 FROM m_portfolio_command_source WHERE command_as_json LIKE CONCAT('%', ?, '%')";

    private static final Duration READ_INTERVAL = Duration.ofMillis(50);

    private final FineractTarget target;

    FineractKeyPurge(FineractTarget target) {
        this.target = target;
    }

    @Override
    public boolean purge(IntentId intent, Duration timeout) throws InterruptedException {
        target.purgeProcessedCommands();
        long deadline = System.nanoTime() + timeout.toNanos();
        try (Connection c = target.readOnlyDataSource().getConnection()) {
            c.setReadOnly(true);
            c.setAutoCommit(false);
            try (PreparedStatement s = c.prepareStatement(RECORDED_SQL)) {
                s.setString(1, intent.value().toString());
                while (true) {
                    boolean recorded;
                    try (ResultSet rs = s.executeQuery()) {
                        recorded = rs.next();
                    }
                    c.rollback();
                    if (!recorded) {
                        return true;
                    }
                    if (System.nanoTime() > deadline) {
                        return false;
                    }
                    // The job runs asynchronously; its effect is a database state, polled like the commit signal.
                    Thread.sleep(READ_INTERVAL);
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("could not read Fineract's command rows", e);
        }
    }
}
