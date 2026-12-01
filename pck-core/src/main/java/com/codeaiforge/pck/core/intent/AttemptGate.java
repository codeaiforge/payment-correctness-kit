/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.intent;

import com.codeaiforge.pck.core.model.Attempt;
import com.codeaiforge.pck.core.model.AttemptOutcome;
import com.codeaiforge.pck.core.model.IntentId;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * The single entry point through which attempts are sent and recorded. It refuses an intent that is not in the log
 * <em>before</em> anything is sent, enforcing invariant 2.
 */
public final class AttemptGate {

    private final IntentLog log;
    private final Clock clock;

    /**
     * @param log the intent log consulted before every attempt
     * @param clock the source of {@link Attempt#sentAt()}
     */
    public AttemptGate(IntentLog log, Clock clock) {
        this.log = Objects.requireNonNull(log, "log must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Checks the log, then sends the attempt and records what was observed.
     *
     * @param id the intent to attempt
     * @param attemptNumber 1 for the first attempt
     * @param send sends the attempt; invoked only if the intent is logged
     * @return the attempt
     * @throws IllegalStateException if the intent is not logged; {@code send} is then not invoked
     */
    public Attempt permit(IntentId id, int attemptNumber, Supplier<AttemptOutcome> send) {
        if (!log.contains(id)) {
            throw new IllegalStateException("intent not logged: " + (id == null ? null : id.value()));
        }
        Instant sentAt = clock.instant();
        return new Attempt(id, attemptNumber, sentAt, send.get());
    }
}
