/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.scenarios;

import com.codeaiforge.pck.core.model.ScenarioId;
import com.codeaiforge.pck.core.scenario.Scenario;
import com.codeaiforge.pck.core.scenario.TrialResult;
import com.codeaiforge.pck.faults.FaultInjector;
import java.util.List;

/**
 * One of the two controls that run before any scenario (invariant 3). If either fails, the run is void: the kit
 * cannot tell this target's duplicates apart from its own blind spots.
 */
public sealed interface Control extends Scenario permits NegativeControl, PositiveControl {

    /**
     * @param trials every trial of the run, from the ledger; at least one
     * @return whether the control passed, by its {@link Rule}, with one line of evidence
     */
    default Result judge(List<TrialResult> trials) {
        Rule.Outcome o = Rule.of(id()).orElseThrow().apply(trials);
        return new Result(id(), o.passed(), o.evidence());
    }

    /**
     * Both controls, negative first.
     *
     * @param faults the injector in front of the target the controls run against
     */
    static List<Control> both(FaultInjector faults) {
        return List.of(new NegativeControl(), new PositiveControl(faults));
    }

    /**
     * A control's outcome.
     *
     * @param id the control's scenario id
     * @param passed whether every trial met the control's rule
     * @param evidence one line: how many trials met it, and the first that did not
     */
    record Result(ScenarioId id, boolean passed, String evidence) {
        public Result {
            if (id == null || evidence == null || evidence.isBlank()) {
                throw new IllegalArgumentException("id and evidence must be present");
            }
        }
    }
}
