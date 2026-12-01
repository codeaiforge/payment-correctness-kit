/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.runner;

import com.codeaiforge.pck.core.intent.InMemoryIntentLog;
import com.codeaiforge.pck.core.intent.IntentLog;
import com.codeaiforge.pck.core.model.CellId;
import com.codeaiforge.pck.core.scenario.Scenario;
import com.codeaiforge.pck.core.scenario.TrialContext;
import com.codeaiforge.pck.core.scenario.TrialResult;
import com.codeaiforge.pck.core.seed.Seeds;
import com.codeaiforge.pck.core.target.TargetAdapter;
import com.codeaiforge.pck.core.target.TargetHandle;
import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.SplittableRandom;

/**
 * Runs one scenario {@code n} times against one started target and writes every trial's row.
 *
 * <ul>
 *   <li>Each trial's seed is {@link Seeds#derive}{@code (scenario, cell, runIndex)}, and its only randomness is a
 *       {@link SplittableRandom} seeded with it, so any trial can be rerun alone (invariant 5).
 *   <li>Time comes only from the injected clock.
 *   <li>One intent log serves the whole run; a trial whose intent is not in it, or whose result carries another seed,
 *       stops the run: its row would not be what invariants 2 and 5 promise.
 * </ul>
 */
public final class TrialLoop {

    /**
     * Where a run's attempts go.
     *
     * @param adapter the target's adapter
     * @param handle the started target
     * @param endpoint the target's base URI, or a fault proxy in front of it
     */
    public record Target(TargetAdapter adapter, TargetHandle handle, URI endpoint) {
        public Target {
            Objects.requireNonNull(adapter, "adapter must not be null");
            Objects.requireNonNull(handle, "handle must not be null");
            Objects.requireNonNull(endpoint, "endpoint must not be null");
        }
    }

    private final Clock clock;

    /** @param clock the only source of time for every trial */
    public TrialLoop(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * @param n trials, {@code >= 1}
     * @return every trial's result, in order; each was written before the next trial started
     * @throws IllegalStateException if a trial breaks invariant 2 or 5
     */
    public List<TrialResult> run(Scenario scenario, CellId cell, int n, Target target, ResultWriter out)
            throws IOException {
        if (n < 1) {
            throw new IllegalArgumentException("n must be >= 1: " + n);
        }
        IntentLog log = new InMemoryIntentLog();
        List<TrialResult> results = new ArrayList<>(n);
        for (int runIndex = 0; runIndex < n; runIndex++) {
            long seed = Seeds.derive(scenario.id(), cell, runIndex);
            TrialContext context = new TrialContext(
                    target.adapter(),
                    target.handle(),
                    target.endpoint(),
                    log,
                    new SplittableRandom(seed),
                    clock,
                    seed,
                    runIndex);
            TrialResult result = scenario.runTrial(context);
            if (result.seed() != seed) {
                throw new IllegalStateException(
                        "trial " + runIndex + " reported seed " + result.seed() + ", expected " + seed);
            }
            if (!log.contains(result.intentId())) {
                throw new IllegalStateException("trial " + runIndex + " reported an intent that was never logged: "
                        + result.intentId().value());
            }
            out.write(result);
            results.add(result);
        }
        return results;
    }
}
