/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.scenarios;

import com.codeaiforge.pck.core.model.ScenarioId;
import com.codeaiforge.pck.core.scenario.Family;

/**
 * A catalogue entry: what a scenario is and asks, independent of any target.
 *
 * @param id the stable scenario id
 * @param family its family
 * @param title what the scenario does
 * @param question the yes/no question it answers from the ledger
 * @param control whether it is one of the controls that run first and void the run if they fail
 */
public record ScenarioDescriptor(ScenarioId id, Family family, String title, String question, boolean control) {

    public ScenarioDescriptor {
        if (id == null || family == null) {
            throw new IllegalArgumentException("id and family must not be null");
        }
        if (title == null || title.isBlank() || question == null || question.isBlank()) {
            throw new IllegalArgumentException("title and question must not be blank");
        }
    }
}
