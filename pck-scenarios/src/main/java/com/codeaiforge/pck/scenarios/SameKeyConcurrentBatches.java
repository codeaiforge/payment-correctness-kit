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
import java.util.Optional;

/**
 * F1-S7: the same intent, with the same key, as the only request of two batches sent at once, each in one enclosing
 * transaction (ADR-0021). Does exactly one batch commit? The event is any execution count other than one. Each batch's
 * answer is recorded; no batch is retried.
 *
 * <p>Runs only on a target with such a batch; elsewhere it is refused before the controls.
 */
public final class SameKeyConcurrentBatches implements Question {

    static final ScenarioId ID = new ScenarioId("F1-S7");
    static final int BATCHES = 2;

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
        return adapter.batch(target).isPresent()
                ? Optional.empty()
                : Optional.of(adapter.name() + " has no batch in one enclosing transaction: F1-S7 cannot run on it");
    }

    @Override
    public TrialResult runTrial(TrialContext context) {
        Trial trial = Trial.begin(context, id -> new KeyPolicy.SameKey("pck-" + id.value()));
        trial.sendBatchesConcurrently(context.adapter().batch(context.target()).orElseThrow(), BATCHES);
        return trial.end();
    }
}
