/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.target;

import com.codeaiforge.pck.core.model.AttemptOutcome;
import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.model.KeyPolicy;
import com.codeaiforge.pck.core.model.Operation;
import java.net.URI;
import java.time.Duration;
import java.util.Optional;

/**
 * Everything the kit knows about one kind of target. A new system needs one implementation of this interface and no
 * change to the core.
 */
public interface TargetAdapter extends AutoCloseable {

    /** @return the adapter's name, for example {@code reference} or {@code fineract} */
    String name();

    /**
     * Brings the target up or attaches to it. Implementations call {@link EnvironmentGuard#requireNonProduction}
     * first.
     */
    TargetHandle start(TargetConfig config);

    /**
     * A valid operation for this target: accounts it knows and an amount it accepts. Scenarios know no target, so
     * they take their operations from here (ADR-0010). An adapter may hand out a fresh account on every call
     * (ADR-0014), so a scenario asks once per intent and keeps the operation; the intent log records it.
     *
     * @param target the started target
     * @param intentId the identity the operation carries
     */
    Operation operation(TargetHandle target, IntentId intentId);

    /**
     * Sends one attempt and returns what was observed. The outcome is recorded, never used as a verdict.
     *
     * @param target the started target
     * @param endpoint where to send: {@code target.baseUri()}, or a fault proxy in front of it (ADR-0008)
     * @param timeout the client timeout for this attempt
     */
    AttemptOutcome send(TargetHandle target, URI endpoint, Operation operation, KeyPolicy keyPolicy, Duration timeout);

    /** @return a read-only oracle over the target's ledger */
    LedgerOracle oracle(TargetHandle target);

    /** @return the target's commit signal, used by fault triggers */
    CommitSignal commitSignal(TargetHandle target);

    /** @return the target's crash point, if it can kill its process between a claim and its outcome (ADR-0018) */
    default Optional<CrashPoint> crashPoint(TargetHandle target) {
        return Optional.empty();
    }

    /** @return the target's purge of processed idempotency keys, if it has one (ADR-0020) */
    default Optional<KeyPurge> keyPurge(TargetHandle target) {
        return Optional.empty();
    }

    /** @return the target's batch in one enclosing transaction, if it has one (ADR-0021) */
    default Optional<Batch> batch(TargetHandle target) {
        return Optional.empty();
    }

    /** @return a way to make an operation fail with an error the target treats as recoverable (ADR-0023) */
    default Optional<RecoverableFailure> recoverableFailure(TargetHandle target) {
        return Optional.empty();
    }

    /** @return a switch for seeded-defect mode, if the target supports one */
    default Optional<IdempotencyBypass> idempotencyBypass() {
        return Optional.empty();
    }

    @Override
    void close();
}
