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
 * F1-S6: the target claims an intent's key, its process is killed before it records the outcome and restarted (ADR-0018);
 * then the client retries with the same key under the trial's retry policy. Does the client ever get a definitive
 * answer? The event is a duplicate, a missed execution, or no definitive answer within 60 s of the first attempt.
 *
 * <p>Runs only on a target with a crash point. A trial whose claim is never observed did not kill anything, so it stops
 * the run rather than count as evidence.
 */
public final class KillAfterClaim implements Question {

    static final ScenarioId ID = new ScenarioId("F1-S6");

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
        return adapter.crashPoint(target).isPresent()
                ? Optional.empty()
                : Optional.of(adapter.name() + " has no crash point: F1-S6 cannot kill its process between a claim and"
                        + " its outcome");
    }

    @Override
    public TrialResult runTrial(TrialContext context) {
        Trial trial = Trial.begin(context, id -> new KeyPolicy.SameKey("pck-" + id.value()));
        if (!trial.sendWithCrash(context.adapter().crashPoint(context.target()).orElseThrow())) {
            throw new IllegalStateException(
                    "claim of intent " + trial.intentId().value() + " not observed within " + Trial.COMMIT_TIMEOUT
                            + ": the trial cannot test a kill between claim and outcome");
        }
        trial.retryUntilDefinitive();
        return trial.end();
    }
}
