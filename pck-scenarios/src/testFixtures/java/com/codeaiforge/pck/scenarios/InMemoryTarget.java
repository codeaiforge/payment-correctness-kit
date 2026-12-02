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
import com.codeaiforge.pck.core.target.Batch;
import com.codeaiforge.pck.core.target.CommitSignal;
import com.codeaiforge.pck.core.target.CrashPoint;
import com.codeaiforge.pck.core.target.KeyPurge;
import com.codeaiforge.pck.core.target.LedgerOracle;
import com.codeaiforge.pck.core.target.RecoverableFailure;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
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
    private boolean stuckClaims;
    private boolean keepKeysOnPurge;
    private boolean noKeyPurge;
    private boolean purgeFails;
    private boolean noBatch;
    private boolean noRecoverableFailure;
    private boolean keepKeyOnRecoverableError;
    private boolean failureDoesNotFail;
    private final Set<AccountRef> failing = new HashSet<>();
    private final Map<IntentId, String> keyOfIntent = new HashMap<>();
    private final Set<String> stuck = new HashSet<>();
    private AccountRef heldAccount;
    private IntentId claimedIntent;
    private boolean killed;
    private CountDownLatch claimSeen = new CountDownLatch(0);
    private CountDownLatch released = new CountDownLatch(0);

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

    /** For F1-S5: a purge reports success but the target still recognises the purged keys, so a late retry replays. */
    public synchronized InMemoryTarget keepKeysOnPurge() {
        keepKeysOnPurge = true;
        return this;
    }

    /** A target without a key purge, on which F1-S5 cannot run. */
    public synchronized InMemoryTarget withoutKeyPurge() {
        noKeyPurge = true;
        return this;
    }

    /** A purge whose record never disappears within its timeout. */
    public synchronized InMemoryTarget purgeFails() {
        purgeFails = true;
        return this;
    }

    /** A target without a batch in one enclosing transaction, on which F1-S7 cannot run. */
    public synchronized InMemoryTarget withoutBatch() {
        noBatch = true;
        return this;
    }

    /** A target that cannot make an operation fail recoverably, on which F1-S8 cannot run. */
    public synchronized InMemoryTarget withoutRecoverableFailure() {
        noRecoverableFailure = true;
        return this;
    }

    /** Defect for F1-S8: a recoverable error keeps the key, so the retry replays the failure and nothing executes. */
    public synchronized InMemoryTarget keepKeyOnRecoverableError() {
        keepKeyOnRecoverableError = true;
        return this;
    }

    /** An armed failure that does not make the operation fail. */
    public synchronized InMemoryTarget failureDoesNotFail() {
        failureDoesNotFail = true;
        return this;
    }

    /** Defect for F1-S6: a claim whose process was killed is never released, so retries get 425 for ever. */
    public synchronized InMemoryTarget stuckClaims() {
        stuckClaims = true;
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
    public AttemptOutcome send(
            TargetHandle target, URI endpoint, Operation operation, KeyPolicy keyPolicy, Duration timeout) {
        String key = switch (keyPolicy) {
            case KeyPolicy.SameKey k -> k.key();
            case KeyPolicy.ReusedKeyDifferentPayload k -> k.key();
            case KeyPolicy.NoKey k -> null;
        };
        CountDownLatch wait;
        synchronized (this) {
            if (key != null) {
                keyOfIntent.putIfAbsent(operation.intentId(), key);
            }
            if (failing.contains(operation.account())) {
                // A recoverable error releases the key, unless the defect keeps it.
                if (key != null && keepKeyOnRecoverableError) {
                    keys.add(key);
                }
                return new AttemptOutcome.HttpOutcome(403, Duration.ZERO);
            }
            if (key != null && stuck.contains(key)) {
                return new AttemptOutcome.HttpOutcome(425, Duration.ZERO);
            }
            boolean claims = operation.account().equals(heldAccount)
                    && claimedIntent == null
                    && key != null
                    && !ignoreKeys
                    && keys.add(key);
            if (!claims) {
                return execute(operation, keyPolicy, timeout);
            }
            // Inside the crash window: the key is claimed, and the outcome waits until the hold closes.
            claimedIntent = operation.intentId();
            claimSeen.countDown();
            wait = released;
        }
        try {
            wait.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new AttemptOutcome.ConnectionFailed("interrupted");
        }
        synchronized (this) {
            if (killed) {
                if (stuckClaims) {
                    stuck.add(key);
                } else {
                    keys.remove(key);
                }
                return new AttemptOutcome.ConnectionFailed("killed");
            }
            book(operation);
            return new AttemptOutcome.HttpOutcome(status, Duration.ZERO);
        }
    }

    private AttemptOutcome execute(Operation operation, KeyPolicy keyPolicy, Duration timeout) {
        boolean replay = !ignoreKeys
                && switch (keyPolicy) {
                    case KeyPolicy.SameKey k -> !keys.add(k.key());
                    case KeyPolicy.ReusedKeyDifferentPayload k -> !keys.add(k.key());
                    case KeyPolicy.NoKey k -> dedupByReference && executions.containsKey(operation.intentId());
                };
        if (!replay) {
            book(operation);
        }
        return dropResponses
                ? new AttemptOutcome.TimedOut(timeout)
                : new AttemptOutcome.HttpOutcome(status, Duration.ZERO);
    }

    private void book(Operation operation) {
        int times = executeTwice ? 2 : 1;
        executions.merge(operation.intentId(), times, Integer::sum);
        BigDecimal moved = operation.amount().amount().multiply(BigDecimal.valueOf(times));
        balances.merge(operation.account(), moved.negate(), BigDecimal::add);
        balances.merge(operation.counterparty().orElseThrow(), moved, BigDecimal::add);
    }

    /** A key purge that forgets the intent's key, unless {@link #keepKeysOnPurge()}. */
    @Override
    public synchronized Optional<KeyPurge> keyPurge(TargetHandle target) {
        if (noKeyPurge) {
            return Optional.empty();
        }
        return Optional.of((intent, timeout) -> {
            synchronized (this) {
                if (purgeFails) {
                    return false;
                }
                if (!keepKeysOnPurge) {
                    keys.remove(keyOfIntent.get(intent));
                }
                return true;
            }
        });
    }

    /** A recoverable failure: while armed, the operation's account answers 403 and executes nothing. */
    @Override
    public synchronized Optional<RecoverableFailure> recoverableFailure(TargetHandle target) {
        if (noRecoverableFailure) {
            return Optional.empty();
        }
        return Optional.of(operation -> {
            synchronized (this) {
                if (!failureDoesNotFail) {
                    failing.add(operation.account());
                }
            }
            return () -> {
                synchronized (this) {
                    failing.remove(operation.account());
                }
            };
        });
    }

    /** A batch that runs its request as {@link #send} does; a batch whose key was already seen rolls back with 409. */
    @Override
    public synchronized Optional<Batch> batch(TargetHandle target) {
        if (noBatch) {
            return Optional.empty();
        }
        return Optional.of((endpoint, operation, keyPolicy, timeout) -> {
            synchronized (this) {
                int before = executions.getOrDefault(operation.intentId(), 0);
                AttemptOutcome answer = execute(operation, keyPolicy, timeout);
                return executions.getOrDefault(operation.intentId(), 0) > before
                        ? answer
                        : new AttemptOutcome.HttpOutcome(409, Duration.ZERO);
            }
        });
    }

    /**
     * A crash point: while held, the first keyed attempt on the held account claims its key and waits; a kill drops it
     * unexecuted, and the claim is released, or kept for ever under {@link #stuckClaims()}.
     */
    @Override
    public Optional<CrashPoint> crashPoint(TargetHandle target) {
        return Optional.of(operation -> {
            synchronized (InMemoryTarget.this) {
                heldAccount = operation.account();
                claimedIntent = null;
                killed = false;
                claimSeen = new CountDownLatch(1);
                released = new CountDownLatch(1);
            }
            return new CrashPoint.Hold() {
                @Override
                public boolean awaitClaim(Duration timeout) throws InterruptedException {
                    return claimSeen.await(timeout.toMillis(), TimeUnit.MILLISECONDS);
                }

                @Override
                public void killClaimant() {
                    synchronized (InMemoryTarget.this) {
                        if (claimedIntent == null) {
                            throw new IllegalStateException("nothing claimed");
                        }
                        killed = true;
                    }
                }

                @Override
                public void close() {
                    synchronized (InMemoryTarget.this) {
                        heldAccount = null;
                        released.countDown();
                    }
                }
            };
        });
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
