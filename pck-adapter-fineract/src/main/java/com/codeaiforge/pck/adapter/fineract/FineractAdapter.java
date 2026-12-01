/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.fineract;

import com.codeaiforge.pck.core.model.AttemptOutcome;
import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.model.KeyPolicy;
import com.codeaiforge.pck.core.model.Operation;
import com.codeaiforge.pck.core.target.CommitSignal;
import com.codeaiforge.pck.core.target.EnvironmentGuard;
import com.codeaiforge.pck.core.target.LedgerOracle;
import com.codeaiforge.pck.core.target.TargetAdapter;
import com.codeaiforge.pck.core.target.TargetConfig;
import com.codeaiforge.pck.core.target.TargetHandle;
import java.net.URI;
import java.time.Duration;

/**
 * Target adapter for Apache Fineract®, {@code develop} at the commit pinned by the Fineract idempotency study. The
 * money-moving endpoints exercised are loan repayment, savings deposit and account transfer.
 *
 * <p>This project is independent and is not affiliated with or endorsed by the Apache Software Foundation.
 *
 * <p>Scaffold only: {@link #start} refuses production, then every operation throws until milestone M2.
 */
public final class FineractAdapter implements TargetAdapter {

    private static final String NOT_YET = "Implemented in M2: fineract adapter";

    @Override
    public String name() {
        return "fineract";
    }

    @Override
    public TargetHandle start(TargetConfig config) {
        EnvironmentGuard.requireNonProduction(config);
        throw new UnsupportedOperationException(NOT_YET);
    }

    @Override
    public Operation operation(TargetHandle target, IntentId intentId) {
        throw new UnsupportedOperationException(NOT_YET);
    }

    @Override
    public AttemptOutcome send(
            TargetHandle target, URI endpoint, Operation operation, KeyPolicy keyPolicy, Duration timeout) {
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
