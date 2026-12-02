/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.scenarios;

import com.codeaiforge.pck.core.model.Attempt;
import com.codeaiforge.pck.core.model.AttemptOutcome.HttpOutcome;
import com.codeaiforge.pck.core.model.ScenarioId;
import com.codeaiforge.pck.core.scenario.TrialResult;
import java.util.List;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.Function;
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
 * @param note one more clause of evidence about all trials, from what a result row records; empty for none
 */
public record Rule(
        ScenarioId id,
        Predicate<TrialResult> event,
        boolean expectsEvents,
        String phrase,
        Function<List<TrialResult>, String> note) {

    private static final Function<List<TrialResult>, String> NO_NOTE = trials -> "";

    private static final List<Rule> ALL = List.of(
            new Rule(
                    NegativeControl.ID,
                    t -> t.executions() != 1 || t.drift().amount().signum() != 0,
                    false,
                    "executed exactly once with zero drift",
                    NO_NOTE),
            new Rule(PositiveControl.ID, TrialResult::duplicate, true, "show a duplicate", NO_NOTE),
            new Rule(SameKeyConcurrent.ID, TrialResult::duplicate, false, "executed at most once", NO_NOTE),
            new Rule(
                    LostResponseSameKey.ID,
                    t -> t.duplicate() || t.timeToDefinitiveAnswer().isEmpty(),
                    false,
                    "executed at most once with a definitive answer",
                    NO_NOTE),
            new Rule(SameKeyAfterPurge.ID, TrialResult::duplicate, false, "executed at most once", NO_NOTE),
            new Rule(
                    KillAfterClaim.ID,
                    t -> t.duplicate()
                            || t.missed()
                            || t.timeToDefinitiveAnswer().isEmpty(),
                    false,
                    "executed at most once, none missed, with a definitive answer",
                    NO_NOTE),
            new Rule(
                    SameKeyConcurrentBatches.ID,
                    t -> t.executions() != 1,
                    false,
                    "executed exactly once",
                    Rule::answers),
            new Rule(
                    RecoverableErrorThenRetry.ID,
                    t -> t.executions() != 1,
                    false,
                    "executed exactly once after the retry",
                    Rule::answers),
            new Rule(
                    SameKeyDifferentPayload.ID,
                    TrialResult::duplicate,
                    false,
                    "executed the key once",
                    Rule::secondRequestAnswers));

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
     * Every status the attempts were answered with, and how often: for F1-S7 the losing batch's answer, for F1-S8 the
     * recoverable error's and the retry's.
     */
    static String answers(List<TrialResult> trials) {
        SortedMap<String, Integer> seen = new TreeMap<>();
        for (TrialResult t : trials) {
            for (Attempt a : t.attempts()) {
                String answer = a.outcome() instanceof HttpOutcome h
                        ? h.label()
                        : a.outcome().getClass().getSimpleName();
                seen.merge(answer, 1, Integer::sum);
            }
        }
        StringBuilder note = new StringBuilder("answered");
        seen.forEach(
                (answer, count) -> note.append(' ').append(answer).append(" ×").append(count));
        return note.toString();
    }

    /**
     * F1-S4: how each trial's second request was first answered. Its attempts follow the first intent's, which stop at
     * the first definitive answer or after {@link Trial#MAX_ATTEMPTS}, so the row's statuses alone locate it.
     */
    static String secondRequestAnswers(List<TrialResult> trials) {
        int rejected = 0;
        int replayed = 0;
        int other = 0;
        for (TrialResult t : trials) {
            List<Attempt> attempts = t.attempts();
            int firstDefinitive = -1;
            for (int i = 0; i < attempts.size() && i < Trial.MAX_ATTEMPTS; i++) {
                if (attempts.get(i).outcome().definitive()) {
                    firstDefinitive = i;
                    break;
                }
            }
            int second = firstDefinitive >= 0 ? firstDefinitive + 1 : Trial.MAX_ATTEMPTS;
            if (second < attempts.size() && attempts.get(second).outcome() instanceof HttpOutcome h) {
                if (h.status() >= 400 && h.status() < 500) {
                    rejected++;
                } else if (h.successful()) {
                    replayed++;
                } else {
                    other++;
                }
            } else {
                other++;
            }
        }
        return "second request: " + rejected + " rejected (4xx), " + replayed + " answered 2xx, " + other + " other";
    }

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
        String note = this.note.apply(trials);
        String counted = (n - events) + "/" + n + " trials " + phrase + (note.isEmpty() ? "" : "; " + note);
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
