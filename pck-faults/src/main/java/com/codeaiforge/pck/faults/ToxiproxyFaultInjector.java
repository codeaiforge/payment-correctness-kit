/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.faults;

import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.target.CommitSignal;
import java.util.Objects;
import org.testcontainers.toxiproxy.ToxiproxyContainer;

/**
 * Injects network faults through Toxiproxy between the runner and the target.
 *
 * <p>Faults fire on the target's {@link CommitSignal}, never on a fixed delay or {@code Thread.sleep} (invariant 4):
 * a "lost response after commit" must drop exactly the response of a committed operation, whatever the timing.
 *
 * <p>Scaffold only: every method throws until milestone M1.
 */
public final class ToxiproxyFaultInjector implements FaultInjector {

    private static final String NOT_YET = "Implemented in M1: lost-response fault";

    private final ToxiproxyContainer toxiproxy;
    private final CommitSignal commitSignal;

    /**
     * @param toxiproxy the proxy in front of the target
     * @param commitSignal the target's commit signal that triggers each fault
     */
    public ToxiproxyFaultInjector(ToxiproxyContainer toxiproxy, CommitSignal commitSignal) {
        this.toxiproxy = Objects.requireNonNull(toxiproxy, "toxiproxy must not be null");
        this.commitSignal = Objects.requireNonNull(commitSignal, "commitSignal must not be null");
    }

    @Override
    public void arm(Fault fault, IntentId target) {
        throw new UnsupportedOperationException(NOT_YET);
    }

    @Override
    public void disarm() {
        throw new UnsupportedOperationException(NOT_YET);
    }
}
