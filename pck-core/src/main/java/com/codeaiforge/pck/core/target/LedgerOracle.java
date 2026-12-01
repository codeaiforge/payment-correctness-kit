/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.target;

import com.codeaiforge.pck.core.model.AccountRef;
import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.model.Money;
import java.util.Collection;
import java.util.Map;

/** Read-only view of the target's ledger: the only source of verdicts (invariant 1). */
public interface LedgerOracle {

    /**
     * @param ids the intents to look up
     * @return how many times each intent executed; every requested id is present, 0 if it never executed
     */
    Map<IntentId, Integer> executions(Collection<IntentId> ids);

    /** @return the balance of every account */
    Map<AccountRef, Money> balances();
}
