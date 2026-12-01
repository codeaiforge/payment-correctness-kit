/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.model;

/** The kinds of money-moving operation the kit sends. Only {@link #TRANSFER} has a counterparty. */
public enum OperationKind {
    REPAYMENT,
    DEPOSIT,
    WITHDRAWAL,
    TRANSFER,
    PAYMENT
}
