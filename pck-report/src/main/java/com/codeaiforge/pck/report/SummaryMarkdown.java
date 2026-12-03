/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.report;

import com.codeaiforge.pck.core.model.ScenarioId;
import com.codeaiforge.pck.core.scenario.Verdict;
import com.codeaiforge.pck.core.stats.RuleOfThree;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** Renders {@code summary.md}: one table per run, the same runs and numbers as {@link SummaryJson}. */
public final class SummaryMarkdown {

    private SummaryMarkdown() {}

    /**
     * @param runs the runs, in the order to show them
     * @return the document: a section per run with its table, then the scenarios that stopped before their first trial
     */
    public static String document(List<RunSummary> runs) {
        StringBuilder out = new StringBuilder("# Summary\n");
        for (RunSummary run : runs) {
            out.append("\n## ")
                    .append(run.cell().value())
                    .append(", run ")
                    .append(run.label())
                    .append("\n\n")
                    .append(render(run.scenarios()));
            if (!run.stopped().isEmpty()) {
                out.append("\nStopped before their first trial, no verdict: ")
                        .append(run.stopped().stream().map(ScenarioId::value).collect(Collectors.joining(", ")))
                        .append('\n');
            }
        }
        return out.toString();
    }

    /**
     * Renders one row per summary. Rates and bounds are percentages with three decimals; a row with zero events shows
     * the rule-of-three upper bound as {@code < x%} instead of an interval. Statuses count every attempt's outcome by
     * its label in the result files, sorted by label.
     *
     * @param rows the summaries, in the order to show them
     * @return the table, ending with a newline
     */
    public static String render(List<ScenarioSummary> rows) {
        StringBuilder out = new StringBuilder()
                .append("| Scenario | n | Events | Rate | 95% interval | Statuses | Verdict |\n")
                .append("| --- | ---: | ---: | ---: | --- | --- | --- |\n");
        for (ScenarioSummary r : rows) {
            String interval = r.events() == 0
                    ? "< " + percent(RuleOfThree.upper95(r.n()))
                    : percent(r.interval().lower()) + " – "
                            + percent(r.interval().upper());
            out.append("| ")
                    .append(r.id().value())
                    .append(" | ")
                    .append(r.n())
                    .append(" | ")
                    .append(r.events())
                    .append(" | ")
                    .append(percent((double) r.events() / r.n()))
                    .append(" | ")
                    .append(interval)
                    .append(" | ")
                    .append(statuses(r.statusCounts()))
                    .append(" | ")
                    .append(verdict(r.verdict()))
                    .append(" |\n");
        }
        return out.toString();
    }

    private static String statuses(Map<String, Integer> counts) {
        return new TreeMap<>(counts)
                .entrySet().stream().map(e -> e.getKey() + " ×" + e.getValue()).collect(Collectors.joining(", "));
    }

    private static String percent(double proportion) {
        return String.format(Locale.ROOT, "%.3f%%", proportion * 100);
    }

    private static String verdict(Verdict v) {
        String text = switch (v) {
            case Verdict.Holds h -> "Holds: " + h.summary();
            case Verdict.Refuted r -> "Refuted: " + r.summary();
            case Verdict.Void x -> "Void: " + x.reason();
        };
        // A pipe would split the cell; a newline would end the row.
        return text.replace("|", "\\|").replace('\n', ' ');
    }
}
