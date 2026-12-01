/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.scenarios;

import com.codeaiforge.pck.core.model.ScenarioId;
import com.codeaiforge.pck.core.scenario.TrialResult;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * How a scenario's trials are judged: which trials show its event, and whether the run passes with none or needs some.
 * A run judges its trials with these rules, and {@code pck report} judges the same trials read back from their CSV
 * files with the same rules, so the two can never disagree. Every rule reads only what a result row records:
 * executions, drift and whether a definitive answer arrived (invariant 1).
 *
 * @param id the scenario
 * @param event whether a trial shows the scenario's event
 * @param expectsEvents true for the positive control, which passes only if some trial shows its event
 * @param phrase what the counted trials did, after "k/n trials"
 */
public record Rule(ScenarioId id, Predicate<TrialResult> event, boolean expectsEvents, String phrase) {

    private static final List<Rule> ALL = List.of(
            new Rule(
                    NegativeControl.ID,
                    t -> t.executions() != 1 || t.drift().amount().signum() != 0,
                    false,
                    "executed exactly once with zero drift"),
            new Rule(PositiveControl.ID, TrialResult::duplicate, true, "show a duplicate"),
            new Rule(SameKeyConcurrent.ID, TrialResult::duplicate, false, "executed at most once"),
            new Rule(
                    LostResponseSameKey.ID,
                    t -> t.duplicate() || t.timeToDefinitiveAnswer().isEmpty(),
                    false,
                    "executed at most once with a definitive answer"));

    /** @return the rule for a scenario, if it is implemented */
    public static Optional<Rule> of(ScenarioId id) {
        return ALL.stream().filter(r -> r.id().equals(id)).findFirst();
    }

    /**
     * What a run's trials show.
     *
     * @param n trials judged
     * @param events trials that show the event
     * @param passed whether the control passed or the scenario holds
     * @param evidence one line: how many trials, and the first exception if the rule failed
     */
    public record Outcome(int n, int events, boolean passed, String evidence) {}

    /**
     * @param trials every trial of a run; at least one
     */
    public Outcome apply(List<TrialResult> trials) {
        if (trials.isEmpty()) {
            throw new IllegalArgumentException(id.value() + " needs at least one trial");
        }
        List<TrialResult> withEvent = trials.stream().filter(event).toList();
        int n = trials.size();
        int events = withEvent.size();
        if (expectsEvents) {
            String evidence = events + "/" + n + " trials " + phrase;
            return new Outcome(n, events, events > 0, events > 0 ? evidence : evidence + "; the oracle saw none");
        }
        String counted = (n - events) + "/" + n + " trials " + phrase;
        if (events == 0) {
            return new Outcome(n, 0, true, counted);
        }
        TrialResult first = withEvent.getFirst();
        return new Outcome(
                n,
                events,
                false,
                counted + "; first exception: intent " + first.intentId().value() + ", executions "
                        + first.executions() + ", drift "
                        + first.drift().amount().toPlainString() + " "
                        + first.drift().currency().getCurrencyCode() + ", answer "
                        + first.timeToDefinitiveAnswer()
                                .map(a -> a.toMillis() + " ms")
                                .orElse("none")
                        + ", seed " + first.seed());
    }
}
