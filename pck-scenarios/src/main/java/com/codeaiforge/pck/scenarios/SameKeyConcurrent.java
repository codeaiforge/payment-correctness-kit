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
import com.codeaiforge.pck.core.scenario.Verdict;
import java.time.Duration;
import java.util.List;

/**
 * F1-S1: the same key in {@code attempts} concurrent attempts, no fault. Does exactly one attempt win? The event is
 * {@code executions > 1} in the ledger; what the attempts were answered does not count.
 */
public final class SameKeyConcurrent implements Question {

    static final ScenarioId ID = new ScenarioId("F1-S1");

    /** Attempts per trial when the runner builds the scenario. */
    // ponytail: fixed; a --concurrency flag when a study needs another N.
    static final int ATTEMPTS = 10;

    static final Duration TIMEOUT = Duration.ofSeconds(10);

    private final int attempts;

    /** @param attempts concurrent attempts per trial, {@code >= 2} */
    public SameKeyConcurrent(int attempts) {
        if (attempts < 2) {
            throw new IllegalArgumentException("concurrent attempts must be >= 2: " + attempts);
        }
        this.attempts = attempts;
    }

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
    public TrialResult runTrial(TrialContext context) {
        Trial trial = Trial.begin(context, id -> new KeyPolicy.SameKey("pck-" + id.value()));
        trial.sendConcurrently(attempts, TIMEOUT);
        return trial.end();
    }

    @Override
    public Verdict judge(List<TrialResult> trials) {
        Control.Result r = Trial.judge(ID, trials, "executed at most once", t -> !t.duplicate());
        return r.passed() ? new Verdict.Holds(r.evidence()) : new Verdict.Refuted(r.evidence());
    }
}
