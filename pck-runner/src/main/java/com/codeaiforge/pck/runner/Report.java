/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.runner;

import com.codeaiforge.pck.core.model.AttemptOutcome.HttpOutcome;
import com.codeaiforge.pck.core.model.CellId;
import com.codeaiforge.pck.core.model.ScenarioId;
import com.codeaiforge.pck.core.scenario.TrialResult;
import com.codeaiforge.pck.core.scenario.Verdict;
import com.codeaiforge.pck.core.stats.Wilson;
import com.codeaiforge.pck.report.ScenarioSummary;
import com.codeaiforge.pck.report.SummaryMarkdown;
import com.codeaiforge.pck.scenarios.Rule;
import com.codeaiforge.pck.scenarios.ScenarioCatalog;
import com.codeaiforge.pck.scenarios.ScenarioDescriptor;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Builds {@code summary.md} from a results directory, {@code <scenario>/<cell>/<run>.csv}. One section per cell and
 * run label: the files one {@code pck run} wrote together. Every file is judged again by its scenario's {@link Rule},
 * from the file alone.
 *
 * <p>Controls first (invariant 3): a passing control shows as Holds; a failed or missing control shows as Void, and
 * so does every scenario of that run, whatever its own trials say.
 */
final class Report {

    record Run(CellId cell, String label) {}

    private Report() {}

    /**
     * @return the Markdown of {@code summary.md}
     * @throws IllegalStateException if {@code results} holds no result file, or a file cannot be judged
     */
    static String build(Path results) throws IOException {
        Map<Run, Map<ScenarioId, Path>> runs =
                new TreeMap<>(Comparator.comparing((Run r) -> r.cell().value()).thenComparing(Run::label));
        for (ScenarioDescriptor d : ScenarioCatalog.all()) {
            Path scenarioDir = results.resolve(d.id().value());
            if (!Files.isDirectory(scenarioDir)) {
                continue;
            }
            for (Path cellDir : list(scenarioDir)) {
                for (Path file : list(cellDir)) {
                    String name = file.getFileName().toString();
                    if (name.endsWith(".csv")) {
                        Run run = new Run(
                                new CellId(cellDir.getFileName().toString()), name.substring(0, name.length() - 4));
                        runs.computeIfAbsent(run, r -> new TreeMap<>(Comparator.comparing(Report::order)))
                                .put(d.id(), file);
                    }
                }
            }
        }
        if (runs.isEmpty()) {
            throw new IllegalStateException("no result files under " + results);
        }
        StringBuilder out = new StringBuilder("# Summary\n");
        for (Map.Entry<Run, Map<ScenarioId, Path>> run : runs.entrySet()) {
            out.append("\n## ")
                    .append(run.getKey().cell().value())
                    .append(", run ")
                    .append(run.getKey().label())
                    .append("\n\n")
                    .append(SummaryMarkdown.render(summarise(run.getValue())));
            List<String> stopped = new ArrayList<>();
            for (Map.Entry<ScenarioId, Path> file : run.getValue().entrySet()) {
                if (ResultReader.read(file.getValue()).isEmpty()) {
                    stopped.add(file.getKey().value());
                }
            }
            if (!stopped.isEmpty()) {
                out.append("\nStopped before their first trial, no verdict: ")
                        .append(String.join(", ", stopped))
                        .append('\n');
            }
        }
        return out.toString();
    }

    private static List<ScenarioSummary> summarise(Map<ScenarioId, Path> files) throws IOException {
        List<ScenarioSummary> rows = new ArrayList<>();
        List<String> failedControls = new ArrayList<>();
        for (ScenarioDescriptor control : ScenarioCatalog.all().stream()
                .filter(ScenarioDescriptor::control)
                .toList()) {
            if (!files.containsKey(control.id())) {
                failedControls.add(control.id().value() + " missing");
            }
        }
        for (Map.Entry<ScenarioId, Path> file : files.entrySet()) {
            ScenarioId id = file.getKey();
            Rule rule = Rule.of(id).orElseThrow(() -> new IllegalStateException("no rule to judge " + file.getValue()));
            List<TrialResult> trials = ResultReader.read(file.getValue());
            boolean control = ScenarioCatalog.find(id).orElseThrow().control();
            if (trials.isEmpty()) {
                // The run stopped before its first trial: no verdict, listed under the table.
                if (control) {
                    failedControls.add(id.value() + " stopped");
                }
                continue;
            }
            Rule.Outcome o = rule.apply(trials);
            Verdict verdict;
            if (control) {
                verdict = o.passed() ? new Verdict.Holds(o.evidence()) : new Verdict.Void(o.evidence());
                if (!o.passed()) {
                    failedControls.add(id.value() + " failed");
                }
            } else {
                verdict = o.passed() ? new Verdict.Holds(o.evidence()) : new Verdict.Refuted(o.evidence());
            }
            rows.add(new ScenarioSummary(
                    id, o.n(), o.events(), Wilson.ci95(o.events(), o.n()), statusCounts(trials), verdict));
        }
        if (failedControls.isEmpty()) {
            return rows;
        }
        String reason = "controls failed: " + String.join(", ", failedControls);
        return rows.stream()
                .map(r -> ScenarioCatalog.find(r.id()).orElseThrow().control()
                        ? r
                        : new ScenarioSummary(
                                r.id(), r.n(), r.events(), r.interval(), r.statusCounts(), new Verdict.Void(reason)))
                .toList();
    }

    /** Controls first, then catalogue order. */
    private static int order(ScenarioId id) {
        List<ScenarioDescriptor> all = ScenarioCatalog.all();
        ScenarioDescriptor d = ScenarioCatalog.find(id).orElseThrow();
        return (d.control() ? 0 : all.size()) + all.indexOf(d);
    }

    private static Map<Integer, Integer> statusCounts(List<TrialResult> trials) {
        return trials.stream()
                .flatMap(t -> t.attempts().stream())
                .<Integer>mapMulti((a, sink) -> {
                    if (a.outcome() instanceof HttpOutcome h) {
                        sink.accept(h.status());
                    }
                })
                .collect(Collectors.toMap(s -> s, s -> 1, Integer::sum));
    }

    private static List<Path> list(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> s = Files.list(dir)) {
            return s.sorted().toList();
        }
    }
}
