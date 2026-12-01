/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.report;

import com.codeaiforge.pck.core.scenario.Verdict;
import com.codeaiforge.pck.core.stats.RuleOfThree;
import java.util.List;
import java.util.Locale;

/** Renders scenario summaries as the Markdown table of {@code summary.md}. */
public final class SummaryMarkdown {

    private SummaryMarkdown() {}

    /**
     * Renders one row per summary. Rates and bounds are percentages with three decimals; a row with zero events shows
     * the rule-of-three upper bound as {@code < x%} instead of an interval.
     *
     * @param rows the summaries, in the order to show them
     * @return the table, ending with a newline
     */
    public static String render(List<ScenarioSummary> rows) {
        StringBuilder out = new StringBuilder()
                .append("| Scenario | n | Events | Rate | 95% interval | Verdict |\n")
                .append("| --- | ---: | ---: | ---: | --- | --- |\n");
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
                    .append(verdict(r.verdict()))
                    .append(" |\n");
        }
        return out.toString();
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
