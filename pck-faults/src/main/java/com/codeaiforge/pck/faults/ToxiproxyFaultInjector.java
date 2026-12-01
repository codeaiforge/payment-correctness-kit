/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.faults;

import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.target.CommitSignal;
import eu.rekawek.toxiproxy.model.ToxicDirection;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.Objects;

/**
 * Injects network faults through a {@link FaultProxy} (ADR-0008).
 *
 * <p>{@link Fault.LostResponseAfterCommit}: from {@link #arm} until {@link #disarm}, requests reach the target and
 * every response is dropped (a Toxiproxy {@code timeout} toxic of 0 on the downstream direction), so the client times
 * out. Whether the target committed is then decided by its {@link CommitSignal} in {@link #awaitTriggered}, never by
 * a fixed delay or {@code Thread.sleep} (invariant 4, ADR-0002).
 *
 * <p>{@link Fault.DelayBeyondTimeout} is not implemented before a scenario needs it. {@link Fault.KillProcessAfterClaim}
 * is not a network fault: the target's {@code CrashPoint} kills its process (ADR-0018). One injector serves one trial
 * at a time.
 */
public final class ToxiproxyFaultInjector implements FaultInjector {

    private static final String TOXIC = "lost-response";

    private final FaultProxy proxy;
    private final CommitSignal commitSignal;
    private Fault armed;
    private IntentId target;

    /**
     * @param proxy the proxy the attempts go through
     * @param commitSignal the target's commit signal, which decides whether the fault was triggered
     */
    public ToxiproxyFaultInjector(FaultProxy proxy, CommitSignal commitSignal) {
        this.proxy = Objects.requireNonNull(proxy, "proxy must not be null");
        this.commitSignal = Objects.requireNonNull(commitSignal, "commitSignal must not be null");
    }

    @Override
    public synchronized void arm(Fault fault, IntentId target) {
        Objects.requireNonNull(fault, "fault must not be null");
        Objects.requireNonNull(target, "target must not be null");
        if (armed != null) {
            throw new IllegalStateException("a fault is already armed: " + armed);
        }
        switch (fault) {
            case Fault.NoFault f -> {}
            case Fault.LostResponseAfterCommit f ->
                io(() -> proxy.proxy().toxics().timeout(TOXIC, ToxicDirection.DOWNSTREAM, 0));
            case Fault.DelayBeyondTimeout f -> throw new UnsupportedOperationException("Implemented in M2: " + f);
            case Fault.KillProcessAfterClaim f ->
                throw new UnsupportedOperationException("a process kill is the target's CrashPoint (ADR-0018): " + f);
        }
        this.armed = fault;
        this.target = target;
    }

    @Override
    public boolean awaitTriggered(Duration timeout) throws InterruptedException {
        Fault fault;
        IntentId intent;
        synchronized (this) {
            if (armed == null) {
                throw new IllegalStateException("no fault is armed");
            }
            fault = armed;
            intent = target;
        }
        return fault instanceof Fault.NoFault || commitSignal.awaitCommit(intent, timeout);
    }

    @Override
    public synchronized void disarm() {
        if (armed instanceof Fault.LostResponseAfterCommit) {
            io(() -> proxy.proxy().toxics().get(TOXIC).remove());
        }
        armed = null;
        target = null;
    }

    private interface ProxyCall {
        void run() throws IOException;
    }

    private static void io(ProxyCall call) {
        try {
            call.run();
        } catch (IOException e) {
            throw new UncheckedIOException("toxiproxy: " + e.getMessage(), e);
        }
    }
}
