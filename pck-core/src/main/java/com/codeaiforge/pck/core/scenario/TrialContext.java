/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.scenario;

import com.codeaiforge.pck.core.intent.IntentLog;
import com.codeaiforge.pck.core.target.TargetAdapter;
import com.codeaiforge.pck.core.target.TargetHandle;
import java.time.Clock;
import java.util.random.RandomGenerator;

/**
 * Everything one trial may use. Randomness and time come only from here.
 *
 * @param adapter the target's adapter
 * @param target the started target
 * @param intentLog the run's intent log
 * @param random seeded from {@code seed}
 * @param clock the run's clock
 * @param seed the trial's seed, recorded in its result
 * @param runIndex 0-based trial index
 */
public record TrialContext(
        TargetAdapter adapter,
        TargetHandle target,
        IntentLog intentLog,
        RandomGenerator random,
        Clock clock,
        long seed,
        int runIndex) {

    public TrialContext {
        if (adapter == null || target == null || intentLog == null || random == null || clock == null) {
            throw new IllegalArgumentException("trial context fields must not be null");
        }
        if (runIndex < 0) {
            throw new IllegalArgumentException("run index must be >= 0: " + runIndex);
        }
    }
}
