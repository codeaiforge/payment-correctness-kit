/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.scenarios;

import com.codeaiforge.pck.core.model.AccountRef;
import com.codeaiforge.pck.core.model.AttemptOutcome;
import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.model.KeyPolicy;
import com.codeaiforge.pck.core.model.Money;
import com.codeaiforge.pck.core.model.Operation;
import com.codeaiforge.pck.core.model.OperationKind;
import com.codeaiforge.pck.core.target.CommitSignal;
import com.codeaiforge.pck.core.target.LedgerOracle;
import com.codeaiforge.pck.core.target.TargetAdapter;
import com.codeaiforge.pck.core.target.TargetConfig;
import com.codeaiforge.pck.core.target.TargetHandle;
import com.codeaiforge.pck.faults.Fault;
import com.codeaiforge.pck.faults.FaultInjector;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A target that lives in memory, with an idempotency layer that honours keys, a ledger, and a fault injector that
 * drops responses. Its defects are switched on to prove the controls catch them.
 */
public final class InMemoryTarget implements TargetAdapter, TargetHandle {

    public static final AccountRef ACCOUNT = new AccountRef("A");
    public static final AccountRef COUNTERPARTY = new AccountRef("B");
    public static final Money AMOUNT = new Money(new BigDecimal("1.00"), java.util.Currency.getInstance("EUR"));

    private final Map<IntentId, Integer> executions = new HashMap<>();
    private final Map<AccountRef, BigDecimal> balances = new HashMap<>();
    private final Set<String> keys = new HashSet<>();
    private boolean dropResponses;
    private boolean executeTwice;
    private boolean dedupByReference;
    private boolean ignoreKeys;
    private int status = 201;

    /** Defect: every request that executes is booked twice, with or without a key. */
    public synchronized InMemoryTarget executeTwice() {
        executeTwice = true;
        return this;
    }

    /** Defect for the positive control: a retry of a known reference is replayed even without a key. */
    public synchronized InMemoryTarget dedupByReference() {
        dedupByReference = true;
        return this;
    }

    /** Defect: keys are not checked, as with idempotency switched off. */
    public synchronized InMemoryTarget ignoreKeys() {
        ignoreKeys = true;
        return this;
    }

    /** Answers every response that is not dropped with {@code status}, whatever happened in the ledger. */
    public synchronized InMemoryTarget respondWith(int status) {
        this.status = status;
        return this;
    }

    /** @return an injector whose lost response drops every response until disarmed, and triggers on execution */
    public FaultInjector faults() {
        return new FaultInjector() {
            private IntentId armed;

            @Override
            public void arm(Fault fault, IntentId target) {
                synchronized (InMemoryTarget.this) {
                    dropResponses = fault instanceof Fault.LostResponseAfterCommit;
                }
                armed = target;
            }

            @Override
            public boolean awaitTriggered(Duration timeout) {
                synchronized (InMemoryTarget.this) {
                    return executions.getOrDefault(armed, 0) > 0;
                }
            }

            @Override
            public void disarm() {
                synchronized (InMemoryTarget.this) {
                    dropResponses = false;
                }
                armed = null;
            }
        };
    }

    @Override
    public String name() {
        return "in-memory";
    }

    @Override
    public TargetHandle start(TargetConfig config) {
        return this;
    }

    @Override
    public URI baseUri() {
        return URI.create("http://in-memory");
    }

    @Override
    public Operation operation(TargetHandle target, IntentId intentId) {
        return new Operation(intentId, OperationKind.TRANSFER, ACCOUNT, Optional.of(COUNTERPARTY), AMOUNT);
    }

    @Override
    public synchronized AttemptOutcome send(
            TargetHandle target, URI endpoint, Operation operation, KeyPolicy keyPolicy, Duration timeout) {
        boolean replay = !ignoreKeys
                && switch (keyPolicy) {
                    case KeyPolicy.SameKey k -> !keys.add(k.key());
                    case KeyPolicy.ReusedKeyDifferentPayload k -> !keys.add(k.key());
                    case KeyPolicy.NoKey k -> dedupByReference && executions.containsKey(operation.intentId());
                };
        if (!replay) {
            int times = executeTwice ? 2 : 1;
            executions.merge(operation.intentId(), times, Integer::sum);
            BigDecimal moved = operation.amount().amount().multiply(BigDecimal.valueOf(times));
            balances.merge(operation.account(), moved.negate(), BigDecimal::add);
            balances.merge(operation.counterparty().orElseThrow(), moved, BigDecimal::add);
        }
        return dropResponses
                ? new AttemptOutcome.TimedOut(timeout)
                : new AttemptOutcome.HttpOutcome(status, Duration.ZERO);
    }

    @Override
    public LedgerOracle oracle(TargetHandle target) {
        return new LedgerOracle() {
            @Override
            public Map<IntentId, Integer> executions(Collection<IntentId> ids) {
                synchronized (InMemoryTarget.this) {
                    return ids.stream()
                            .collect(Collectors.toMap(Function.identity(), id -> executions.getOrDefault(id, 0)));
                }
            }

            @Override
            public Map<AccountRef, Money> balances() {
                synchronized (InMemoryTarget.this) {
                    return balances.entrySet().stream()
                            .collect(Collectors.toMap(
                                    Map.Entry::getKey, e -> new Money(e.getValue(), AMOUNT.currency())));
                }
            }
        };
    }

    @Override
    public CommitSignal commitSignal(TargetHandle target) {
        return (id, timeout) -> {
            synchronized (this) {
                return executions.getOrDefault(id, 0) > 0;
            }
        };
    }

    @Override
    public void close() {}
}
