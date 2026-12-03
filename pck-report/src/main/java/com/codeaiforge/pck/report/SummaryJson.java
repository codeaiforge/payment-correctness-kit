/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.report;

import com.codeaiforge.pck.core.model.ScenarioId;
import com.codeaiforge.pck.core.scenario.Verdict;
import com.codeaiforge.pck.core.stats.RuleOfThree;
import java.util.List;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Renders {@code summary.json}: the same runs and numbers as {@code summary.md}, for CI gates. Rates and bounds are
 * proportions ({@code 0.05}, not {@code 5%}); with zero events the interval is the rule-of-three upper bound, from 0.
 * JDK only: {@code pck-report} depends on nothing but {@code pck-core}.
 */
public final class SummaryJson {

    /**
     * The version of this document's shape (ADR-0031). Adding a field keeps it; removing, renaming or changing the
     * meaning of one raises it.
     */
    public static final int SCHEMA_VERSION = 1;

    private SummaryJson() {}

    /**
     * @param runs the runs, in the order to list them
     * @return the document, ending with a newline
     */
    public static String render(List<RunSummary> runs) {
        return "{\"schemaVersion\": " + SCHEMA_VERSION + ", \"runs\": ["
                + runs.stream().map(SummaryJson::run).collect(Collectors.joining(", ")) + "]}\n";
    }

    private static String run(RunSummary r) {
        return "{\"cell\": " + str(r.cell().value())
                + ", \"run\": " + str(r.label())
                + ", \"scenarios\": ["
                + r.scenarios().stream().map(SummaryJson::scenario).collect(Collectors.joining(", "))
                + "], \"stopped\": ["
                + r.stopped().stream()
                        .map(ScenarioId::value)
                        .map(SummaryJson::str)
                        .collect(Collectors.joining(", "))
                + "]}";
    }

    private static String scenario(ScenarioSummary s) {
        boolean none = s.events() == 0;
        double lower = none ? 0 : s.interval().lower();
        double upper = none ? RuleOfThree.upper95(s.n()) : s.interval().upper();
        String[] verdict = switch (s.verdict()) {
            case Verdict.Holds h -> new String[] {"holds", h.summary()};
            case Verdict.Refuted x -> new String[] {"refuted", x.summary()};
            case Verdict.Void v -> new String[] {"void", v.reason()};
        };
        String statuses = new TreeMap<>(s.statusCounts())
                .entrySet().stream()
                        .map(e -> str(e.getKey()) + ": " + e.getValue())
                        .collect(Collectors.joining(", "));
        return "{\"id\": " + str(s.id().value())
                + ", \"n\": " + s.n()
                + ", \"events\": " + s.events()
                + ", \"rate\": " + (double) s.events() / s.n()
                + ", \"interval\": {\"method\": " + str(none ? "rule-of-three" : "wilson")
                + ", \"lower\": " + lower + ", \"upper\": " + upper + "}"
                + ", \"verdict\": " + str(verdict[0])
                + ", \"evidence\": " + str(verdict[1])
                + ", \"statuses\": {" + statuses + "}}";
    }

    private static String str(String s) {
        StringBuilder out = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.append('"').toString();
    }
}
