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
import com.codeaiforge.pck.core.target.TargetAdapter;
import com.codeaiforge.pck.core.target.TargetHandle;
import java.time.Duration;
import java.util.Optional;

/**
 * F1-S5: an intent is sent with a key and answered; the target purges its processed keys through its own mechanism
 * (ADR-0020); then the client retries with the same key. Does a late retry execute again? The event is a second
 * execution in the ledger.
 *
 * <p>Runs only on a target with a key purge; elsewhere it is refused before the controls, so it is never reported as
 * holding where it did not run. A trial whose key record does not disappear stops the run.
 */
public final class SameKeyAfterPurge implements Question {

    static final ScenarioId ID = new ScenarioId("F1-S5");
    static final Duration PURGE_TIMEOUT = Duration.ofSeconds(30);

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
        return adapter.keyPurge(target).isPresent()
                ? Optional.empty()
                : Optional.of(adapter.name() + " has no purge of processed keys: F1-S5 cannot run on it");
    }

    @Override
    public TrialResult runTrial(TrialContext context) {
        Trial trial = Trial.begin(context, id -> new KeyPolicy.SameKey("pck-" + id.value()));
        trial.send(Trial.CLIENT_TIMEOUT);
        trial.retryUntilDefinitive();
        boolean purged;
        try {
            purged = context.adapter().keyPurge(context.target()).orElseThrow().purge(trial.intentId(), PURGE_TIMEOUT);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted during the purge", e);
        }
        if (!purged) {
            throw new IllegalStateException(
                    "the key of intent " + trial.intentId().value() + " was not purged within " + PURGE_TIMEOUT
                            + ": the trial cannot test a retry after the purge");
        }
        trial.send(Trial.CLIENT_TIMEOUT);
        trial.retryUntilDefinitive();
        return trial.end();
    }
}
