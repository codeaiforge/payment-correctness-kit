/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.model;

import java.util.Optional;

/**
 * One business operation to be executed exactly once.
 *
 * @param intentId the client-side identity of the operation
 * @param kind what the operation does
 * @param account the account debited or credited
 * @param counterparty present for {@link OperationKind#TRANSFER} and absent for every other kind
 * @param amount the amount moved
 */
public record Operation(
        IntentId intentId, OperationKind kind, AccountRef account, Optional<AccountRef> counterparty, Money amount) {

    public Operation {
        if (intentId == null || kind == null || account == null || counterparty == null || amount == null) {
            throw new IllegalArgumentException("operation fields must not be null");
        }
        if ((kind == OperationKind.TRANSFER) != counterparty.isPresent()) {
            throw new IllegalArgumentException(
                    kind == OperationKind.TRANSFER
                            ? "a transfer requires a counterparty"
                            : kind + " must not have a counterparty");
        }
    }
}
