/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.scenarios;

import com.codeaiforge.pck.core.model.ScenarioId;
import com.codeaiforge.pck.core.scenario.Scenario;
import com.codeaiforge.pck.core.scenario.TrialResult;
import com.codeaiforge.pck.core.scenario.Verdict;
import com.codeaiforge.pck.faults.FaultInjector;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * A scenario that answers its catalogue question for a target, run only after both controls passed (invariant 3).
 * Its verdict comes from the trials' ledger results alone (invariant 1).
 */
public sealed interface Question extends Scenario
        permits SameKeyConcurrent, LostResponseSameKey, SameKeyDifferentPayload {

    /**
     * @param trials every trial of the run; at least one
     * @return {@link Verdict.Holds} if no trial shows the scenario's event by its {@link Rule}, {@link
     *     Verdict.Refuted} otherwise
     */
    default Verdict judge(List<TrialResult> trials) {
        Rule.Outcome o = Rule.of(id()).orElseThrow().apply(trials);
        return o.passed() ? new Verdict.Holds(o.evidence()) : new Verdict.Refuted(o.evidence());
    }

    /**
     * @param id a scenario id
     * @return how to build the scenario from the injector in front of the target, if it is implemented
     */
    static Optional<Function<FaultInjector, Question>> find(ScenarioId id) {
        return switch (id.value()) {
            case "F1-S1" -> Optional.of(faults -> new SameKeyConcurrent(SameKeyConcurrent.ATTEMPTS));
            case "F1-S2" -> Optional.of(LostResponseSameKey::new);
            case "F1-S4" -> Optional.of(faults -> new SameKeyDifferentPayload());
            default -> Optional.empty();
        };
    }
}
