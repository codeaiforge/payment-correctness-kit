/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.scenario;

import com.codeaiforge.pck.core.model.ScenarioId;

/** One failure scenario: a question answered from the ledger, trial by trial. */
public interface Scenario {

    /** @return the stable scenario id */
    ScenarioId id();

    /** @return the family it belongs to */
    Family family();

    /** @return the yes/no question it answers */
    String question();

    /**
     * Runs one trial: logs the intent, sends attempts through the gate, injects the fault, then asks the oracle.
     *
     * @param context everything the trial may use; nothing else
     * @return the trial's result
     */
    TrialResult runTrial(TrialContext context);
}
