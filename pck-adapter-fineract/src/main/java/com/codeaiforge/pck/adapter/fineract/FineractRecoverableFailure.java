/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.fineract;

import com.codeaiforge.pck.core.model.Operation;
import com.codeaiforge.pck.core.target.RecoverableFailure;

/**
 * Makes a payment fail with an error listed in Fineract's {@code idempotency-recoverable-error-codes}, through
 * Fineract's own API (ADR-0023). A savings account, the deposit's or the transfer's source, is blocked, then
 * unblocked; a loan's disbursement is undone, then made again on the same date and amount, so its balance is the same
 * before and after.
 */
final class FineractRecoverableFailure implements RecoverableFailure {

    /** Raised by a deposit to a blocked savings account, and by a transfer from one. */
    static final String SAVINGS_BLOCKED = "error.msg.saving.account.blocked.transaction.not.allowed";

    /** Raised by a repayment on a loan that is not active, here one whose disbursement was undone. */
    static final String LOAN_NOT_ACTIVE = "error.msg.loan.must.be.active.fully.paid.or.overpaid";

    private static final String DATED = "\"dateFormat\":\"dd MMMM yyyy\",\"locale\":\"en\"";

    private final FineractTarget target;
    private final String date;

    /** @param date today, as Fineract's setup calls format it */
    FineractRecoverableFailure(FineractTarget target, String date) {
        this.target = target;
        this.date = date;
    }

    @Override
    public Armed arm(Operation operation) {
        String account = operation.account().value();
        long id = Long.parseLong(account.substring(account.indexOf('-') + 1));
        if (account.startsWith("savings-")) {
            target.listRecoverable(SAVINGS_BLOCKED);
            target.api("POST", "/savingsaccounts/" + id + "?command=block", "{\"reasonForBlock\":\"pck F1-S8\"}");
            return () -> target.api("POST", "/savingsaccounts/" + id + "?command=unblock", "{}");
        }
        if (account.startsWith("loan-")) {
            target.listRecoverable(LOAN_NOT_ACTIVE);
            target.api("POST", "/loans/" + id + "?command=undoDisbursal", "{\"note\":\"pck F1-S8\"}");
            return () -> target.api(
                    "POST",
                    "/loans/" + id + "?command=disburse",
                    "{\"actualDisbursementDate\":\"" + date + "\",\"transactionAmount\":" + FineractTarget.PRINCIPAL
                            + "," + DATED + "}");
        }
        throw new IllegalArgumentException("not a Fineract account: " + account);
    }
}
