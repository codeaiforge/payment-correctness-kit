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
import com.codeaiforge.pck.faults.Fault;
import com.codeaiforge.pck.faults.FaultInjector;
import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * F1-S3, the positive control: no key, the response lost after commit, then a retry. Without a key the retry is a new
 * operation to the target, so the ledger should show duplicates. It passes if at least one trial shows one; if none
 * does, the oracle or the fault cannot be trusted to see what the scenarios look for, and every zero-duplicate result
 * of the run is void.
 *
 * <p>The retry is sent only after the injector reports the commit (invariant 4). A trial whose commit is not
 * observed still retries and is judged by the ledger alone, where it shows no duplicate.
 */
public final class PositiveControl implements Control {

    static final ScenarioId ID = new ScenarioId("F1-S3");
    static final Duration COMMIT_TIMEOUT = Duration.ofSeconds(10);

    private final FaultInjector faults;

    /** @param faults the injector in front of the endpoint the trial sends to */
    public PositiveControl(FaultInjector faults) {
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
        Trial trial = Trial.begin(context, id -> new KeyPolicy.NoKey());
        faults.arm(new Fault.LostResponseAfterCommit(), trial.intentId());
        try {
            trial.send(Trial.CLIENT_TIMEOUT);
            faults.awaitTriggered(COMMIT_TIMEOUT);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while waiting for the commit", e);
        } finally {
            faults.disarm();
        }
        trial.send(Trial.CLIENT_TIMEOUT);
        return trial.end();
    }

    /** Passes if at least one trial shows a duplicate: then the oracle can see one on this target. */
    @Override
    public Result judge(List<TrialResult> trials) {
        if (trials.isEmpty()) {
            throw new IllegalArgumentException("a control needs at least one trial");
        }
        long duplicates = trials.stream().filter(TrialResult::duplicate).count();
        String evidence = duplicates + "/" + trials.size() + " trials show a duplicate";
        return new Result(ID, duplicates > 0, duplicates > 0 ? evidence : evidence + "; the oracle saw none");
    }
}
