/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.fineract;

import com.codeaiforge.pck.core.model.OperationKind;
import java.util.Arrays;
import java.util.Locale;

/**
 * The three money-moving endpoints the study measures; a cell runs one of them (ADR-0013). Each knows the ledger row
 * that counts as one execution (ADR-0012): not reversed, joined to its payment detail, whose {@code receipt_number}
 * carries the intent id.
 */
enum Endpoint {

    /** {@code POST /loans/{id}/transactions?command=repayment}; the row is a loan repayment. */
    REPAYMENT(
            OperationKind.REPAYMENT,
            "m_loan_transaction t JOIN m_payment_detail p ON p.id = t.payment_detail_id"
                    + " WHERE t.transaction_type_enum = 2 AND NOT t.is_reversed"),

    /**
     * {@code POST /savingsaccounts/{id}/transactions?command=deposit}; the row is a savings deposit that is not the
     * credit leg of a transfer.
     */
    DEPOSIT(
            OperationKind.DEPOSIT,
            "m_savings_account_transaction t JOIN m_payment_detail p ON p.id = t.payment_detail_id"
                    + " WHERE t.transaction_type_enum = 1 AND NOT t.is_reversed AND NOT t.is_reversal"
                    + " AND NOT EXISTS (SELECT 1 FROM m_account_transfer_transaction x"
                    + " WHERE x.to_savings_transaction_id = t.id OR x.from_savings_transaction_id = t.id)"),

    /** {@code POST /accounttransfers} between two savings accounts; the row is the transfer, not its two legs. */
    TRANSFER(
            OperationKind.TRANSFER,
            "m_account_transfer_transaction t JOIN m_payment_detail p ON p.id = t.payment_detail_id"
                    + " WHERE NOT t.is_reversed");

    private final OperationKind kind;
    private final String executedRows;

    Endpoint(OperationKind kind, String executedRows) {
        this.kind = kind;
        this.executedRows = executedRows;
    }

    /** @param name {@code repayment}, {@code deposit} or {@code transfer}, as in a cell id */
    static Endpoint named(String name) {
        return Arrays.stream(values())
                .filter(e -> e.name().toLowerCase(Locale.ROOT).equals(name))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "unknown Fineract endpoint '" + name + "': repayment, deposit or transfer"));
    }

    OperationKind kind() {
        return kind;
    }

    /** Executions per intent, for {@code JdbcLedgerOracle}. */
    String executionsSql() {
        return "SELECT p.receipt_number AS intent_id, count(*) AS executions FROM " + executedRows
                + " GROUP BY p.receipt_number";
    }

    /** The intent's execution has committed, for {@code JdbcCommitSignal}: one {@code ?}, the intent id. */
    String committedSql() {
        return "SELECT 1 FROM " + executedRows + " AND p.receipt_number = ?";
    }
}
