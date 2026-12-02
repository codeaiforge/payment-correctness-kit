/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.scenarios;

import com.codeaiforge.pck.core.model.KeyPolicy;
import com.codeaiforge.pck.core.model.ScenarioId;
import com.codeaiforge.pck.core.scenario.Family;
import com.codeaiforge.pck.core.scenario.TrialContext;
import com.codeaiforge.pck.core.scenario.TrialResult;
import com.codeaiforge.pck.core.target.RecoverableFailure;
import com.codeaiforge.pck.core.target.TargetAdapter;
import com.codeaiforge.pck.core.target.TargetHandle;
import java.util.Optional;

/**
 * F1-S8: the first attempt fails with an error the target treats as recoverable (ADR-0023); the cause is removed and
 * the client retries with the same key. Is the key released, and does the retry execute exactly once? The event is any
 * execution count other than one.
 *
 * <p>A first attempt that executed did not fail, so its trial tests nothing: the ledger is read after it, and such a
 * trial stops the run. Runs only on a target that can make an operation fail recoverably; elsewhere it is refused
 * before the controls.
 */
public final class RecoverableErrorThenRetry implements Question {

    static final ScenarioId ID = new ScenarioId("F1-S8");

    @Override
    public ScenarioId id() {
        return ID;
    }

    @Override
    public Family family() {
        return Family.F1;
    }

    @Override
    public String question() {
        return ScenarioCatalog.find(ID).orElseThrow().question();
    }

    @Override
    public Optional<String> unsupportedOn(TargetAdapter adapter, TargetHandle target) {
        return adapter.recoverableFailure(target).isPresent()
                ? Optional.empty()
                : Optional.of(adapter.name() + " cannot make an operation fail recoverably: F1-S8 cannot run on it");
    }

    @Override
    public TrialResult runTrial(TrialContext context) {
        Trial trial = Trial.begin(context, id -> new KeyPolicy.SameKey("pck-" + id.value()));
        RecoverableFailure failure =
                context.adapter().recoverableFailure(context.target()).orElseThrow();
        RecoverableFailure.Armed armed = failure.arm(trial.operation());
        try {
            trial.send(Trial.CLIENT_TIMEOUT);
        } finally {
            armed.close();
        }
        if (trial.executionsSoFar() != 0) {
            throw new IllegalStateException("intent " + trial.intentId().value()
                    + " executed on its armed first attempt: the trial cannot test a retry after a recoverable error");
        }
        trial.send(Trial.CLIENT_TIMEOUT);
        trial.retryUntilDefinitive();
        return trial.end();
    }
}
