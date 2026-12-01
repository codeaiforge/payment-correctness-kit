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
import com.codeaiforge.pck.faults.FaultInjector;
import java.util.List;
import java.util.Objects;

/**
 * F1-S2: the same key, the response lost after commit, then retries under the trial's retry policy. Is the stored
 * result replayed, not re-executed? The event is a duplicate in the ledger, or no definitive answer for the client.
 *
 * <p>A trial whose commit is never observed did not lose a response after commit, so it stops the run rather than
 * count as evidence that the scenario holds.
 */
public final class LostResponseSameKey implements Question {

    static final ScenarioId ID = new ScenarioId("F1-S2");

    private final FaultInjector faults;

    /** @param faults the injector in front of the endpoint the trial sends to */
    public LostResponseSameKey(FaultInjector faults) {
        this.faults = Objects.requireNonNull(faults, "faults must not be null");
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
        if (!trial.sendWithResponseLost(faults)) {
            throw new IllegalStateException(
                    "commit of intent " + trial.intentId().value() + " not observed within " + Trial.COMMIT_TIMEOUT
                            + ": the trial cannot test a response lost after commit");
        }
        trial.retryUntilDefinitive();
        return trial.end();
    }

    @Override
    public Verdict judge(List<TrialResult> trials) {
        Control.Result r = Trial.judge(
                ID,
                trials,
                "executed at most once with a definitive answer",
                t -> !t.duplicate() && t.timeToDefinitiveAnswer().isPresent());
        return r.passed() ? new Verdict.Holds(r.evidence()) : new Verdict.Refuted(r.evidence());
    }
}
