/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.genericrest;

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
import java.util.Objects;

/**
 * A target adapter configured by YAML ({@link GenericRestConfig}) instead of code, for simple REST systems.
 *
 * <p>Scaffold only: {@link #start} refuses production, then every operation throws until milestone M3.
 */
public final class GenericRestAdapter implements TargetAdapter {

    private static final String NOT_YET = "Implemented in M3: generic-rest adapter";

    private final GenericRestConfig config;

    /** @param config the loaded and validated target description */
    public GenericRestAdapter(GenericRestConfig config) {
        this.config = Objects.requireNonNull(config, "config must not be null");
    }

    /** @return the target description this adapter was built from */
    public GenericRestConfig config() {
        return config;
    }

    @Override
    public String name() {
        return "generic-rest";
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
