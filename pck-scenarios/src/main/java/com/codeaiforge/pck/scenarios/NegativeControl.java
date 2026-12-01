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
import java.time.Duration;
import java.util.List;

/**
 * C0, the negative control: no fault, one key, one attempt. It passes only if the ledger shows every trial executed
 * exactly once with zero drift; anything else means the oracle or the target counts what did not happen.
 */
public final class NegativeControl implements Control {

    static final ScenarioId ID = new ScenarioId("C0");
    static final Duration TIMEOUT = Duration.ofSeconds(10);

    @Override
    public ScenarioId id() {
        return ID;
    }

    @Override
    public Family family() {
        return Family.CONTROL;
    }

    @Override
    public String question() {
        return ScenarioCatalog.find(ID).orElseThrow().question();
    }

    @Override
    public TrialResult runTrial(TrialContext context) {
        Trial trial = Trial.begin(context, id -> new KeyPolicy.SameKey("pck-" + id.value()));
        trial.send(TIMEOUT);
        return trial.end();
    }

    @Override
    public Result judge(List<TrialResult> trials) {
        return Trial.judge(
                ID,
                trials,
                "executed exactly once with zero drift",
                t -> t.executions() == 1 && t.drift().amount().signum() == 0);
    }
}
