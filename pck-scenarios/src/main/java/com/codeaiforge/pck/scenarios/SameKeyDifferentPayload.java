/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.scenarios;

import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.model.KeyPolicy;
import com.codeaiforge.pck.core.model.Money;
import com.codeaiforge.pck.core.model.Operation;
import com.codeaiforge.pck.core.model.ScenarioId;
import com.codeaiforge.pck.core.scenario.Family;
import com.codeaiforge.pck.core.scenario.TrialContext;
import com.codeaiforge.pck.core.scenario.TrialResult;
import java.math.BigDecimal;

/**
 * F1-S4: an intent is sent with a key and answered; then a second intent reuses the key with another payload, twice
 * the amount on the same accounts. Is the second request rejected rather than silently replayed? The event counted is
 * a second execution under the key, from the ledger; how the second request was answered, a rejection (4xx) or a
 * replay (2xx), is recorded in the row's statuses and summarised in the verdict, never trusted (invariant 1).
 */
public final class SameKeyDifferentPayload implements Question {

    static final ScenarioId ID = new ScenarioId("F1-S4");

    @Override
    public ScenarioId id() {
        return ID;
    }

    @Override
    public Family family() {
        return Family.F1;
    }

    @Override
    public String question() {
        return ScenarioCatalog.find(ID).orElseThrow().question();
    }

    @Override
    public TrialResult runTrial(TrialContext context) {
        Trial trial = Trial.begin(context, id -> new KeyPolicy.SameKey("pck-" + id.value()));
        trial.send(Trial.CLIENT_TIMEOUT);
        trial.retryUntilDefinitive();
        Operation first = trial.operation();
        Money doubled = new Money(
                first.amount().amount().multiply(BigDecimal.TWO), first.amount().currency());
        trial.reuseKey(new Operation(
                IntentId.random(context.random()), first.kind(), first.account(), first.counterparty(), doubled));
        trial.send(Trial.CLIENT_TIMEOUT);
        trial.retryUntilDefinitive();
        return trial.end();
    }
}
