/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.report;

import com.codeaiforge.pck.core.model.ScenarioId;
import com.codeaiforge.pck.core.scenario.Verdict;
import com.codeaiforge.pck.core.stats.Interval;
import java.util.Map;

/**
 * One scenario's line in the summary.
 *
 * @param id the scenario
 * @param n trials run, {@code > 0}
 * @param events trials in which the scenario's event (for example a duplicate) occurred, {@code 0..n}
 * @param interval the 95% interval for the event rate
 * @param statusCounts how often each attempt outcome was observed, by its label in the result files ({@code 201},
 *     {@code 200-replayed}, {@code timeout}, {@code connection-failed}); copied
 * @param verdict the scenario's verdict
 */
public record ScenarioSummary(
        ScenarioId id, int n, int events, Interval interval, Map<String, Integer> statusCounts, Verdict verdict) {

    public ScenarioSummary {
        if (id == null || interval == null || statusCounts == null || verdict == null) {
            throw new IllegalArgumentException("summary fields must not be null");
        }
        if (n <= 0 || events < 0 || events > n) {
            throw new IllegalArgumentException("need n > 0 and 0 <= events <= n: events=" + events + ", n=" + n);
        }
        statusCounts = Map.copyOf(statusCounts);
    }
}
