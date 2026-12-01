/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.runner;

import com.codeaiforge.pck.core.model.CellId;
import com.codeaiforge.pck.core.scenario.TrialResult;
import com.codeaiforge.pck.core.scenario.Verdict;
import com.codeaiforge.pck.faults.FaultInjector;
import com.codeaiforge.pck.scenarios.Control;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Runs both controls before anything else (invariant 3). It builds them itself, so a run can never skip one, and runs
 * both even when the first fails, so the record shows each. Each control's trials are written like any scenario's.
 */
final class ControlGate {

    /**
     * Both controls' results.
     *
     * @param results negative control first
     */
    record Outcome(List<Control.Result> results) {

        /** @return a void verdict naming every failed control, or empty if both passed */
        Optional<Verdict.Void> voided() {
            List<Control.Result> failed =
                    results.stream().filter(r -> !r.passed()).toList();
            if (failed.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(new Verdict.Void(failed.stream()
                    .map(r -> r.id().value() + " failed: " + r.evidence())
                    .collect(Collectors.joining("; "))));
        }
    }

    private ControlGate() {}

    /**
     * @param n trials per control, {@code >= 1}
     * @param faults the injector in front of {@code target.endpoint()}
     * @param run the run's label, shared by both controls' result files
     */
    static Outcome run(
            TrialLoop loop, TrialLoop.Target target, FaultInjector faults, CellId cell, int n, Path results, String run)
            throws IOException {
        List<Control.Result> outcome = new ArrayList<>();
        for (Control control : Control.both(faults)) {
            List<TrialResult> trials;
            try (ResultWriter out = ResultWriter.create(results, control.id(), cell, run)) {
                trials = loop.run(control, cell, n, target, out);
            }
            outcome.add(control.judge(trials));
        }
        return new Outcome(outcome);
    }
}
