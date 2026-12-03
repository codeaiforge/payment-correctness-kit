/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.report;

import com.codeaiforge.pck.core.model.CellId;
import com.codeaiforge.pck.core.model.ScenarioId;
import java.util.List;

/**
 * The files one {@code pck run} wrote together: one cell, one run label.
 *
 * @param cell the cell
 * @param label the run label the files share
 * @param scenarios one summary per scenario with at least one trial, controls first; copied
 * @param stopped scenarios whose file has no trial: the run stopped before it, so they have no verdict; copied
 */
public record RunSummary(CellId cell, String label, List<ScenarioSummary> scenarios, List<ScenarioId> stopped) {

    public RunSummary {
        if (cell == null || label == null || scenarios == null || stopped == null) {
            throw new IllegalArgumentException("run summary fields must not be null");
        }
        scenarios = List.copyOf(scenarios);
        stopped = List.copyOf(stopped);
    }
}
