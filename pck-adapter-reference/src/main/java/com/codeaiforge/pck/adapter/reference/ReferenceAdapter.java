/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.reference;

import com.codeaiforge.pck.core.model.AttemptOutcome;
import com.codeaiforge.pck.core.model.KeyPolicy;
import com.codeaiforge.pck.core.model.Operation;
import com.codeaiforge.pck.core.target.CommitSignal;
import com.codeaiforge.pck.core.target.EnvironmentGuard;
import com.codeaiforge.pck.core.target.LedgerOracle;
import com.codeaiforge.pck.core.target.TargetAdapter;
import com.codeaiforge.pck.core.target.TargetConfig;
import com.codeaiforge.pck.core.target.TargetHandle;
import java.time.Duration;

/**
 * Target adapter for the reference system, {@code codeaiforge/java-payment-service}: the system the controls are
 * proven on first.
 *
 * <p>Scaffold only: {@link #start} refuses production, then every operation throws until milestone M1.
 */
public final class ReferenceAdapter implements TargetAdapter {

    private static final String NOT_YET = "Implemented in M1: reference adapter";

    @Override
    public String name() {
        return "reference";
    }

    @Override
    public TargetHandle start(TargetConfig config) {
        EnvironmentGuard.requireNonProduction(config);
        throw new UnsupportedOperationException(NOT_YET);
    }

    @Override
    public AttemptOutcome send(TargetHandle target, Operation operation, KeyPolicy keyPolicy, Duration timeout) {
        throw new UnsupportedOperationException(NOT_YET);
    }

    @Override
    public LedgerOracle oracle(TargetHandle target) {
        throw new UnsupportedOperationException(NOT_YET);
    }

    @Override
    public CommitSignal commitSignal(TargetHandle target) {
        throw new UnsupportedOperationException(NOT_YET);
    }

    /** Nothing is started yet, so there is nothing to close. */
    @Override
    public void close() {}
}
