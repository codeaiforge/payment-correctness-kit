/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.model;

import java.time.Duration;
import java.util.Set;

/**
 * What the client observed for one attempt. Response bodies are deliberately not kept: they may contain account
 * data, and the verdict never depends on them.
 */
public sealed interface AttemptOutcome
        permits AttemptOutcome.HttpOutcome, AttemptOutcome.TimedOut, AttemptOutcome.ConnectionFailed {

    /**
     * Whether the client can tell from this outcome whether its intent succeeded or failed: a 2xx, or a 4xx other than
     * 408 (timeout), 425 (still in progress) and 429 (rate limited), which ask the client to try again. A timeout, a
     * failed connection and a 5xx leave the outcome unknown. This describes what the client knows, never what the
     * ledger holds (invariant 1).
     */
    default boolean definitive() {
        return this instanceof HttpOutcome h
                && (h.successful() || (h.status() >= 400 && h.status() < 500 && !RETRY_LATER.contains(h.status())));
    }

    /**
     * An HTTP response arrived.
     *
     * @param status 100 to 599
     * @param latency time from send to response
     * @param replayed whether the target said it answered from its idempotency store rather than by processing the
     *     request; recorded as the target states it, never used as a verdict
     */
    record HttpOutcome(int status, Duration latency, boolean replayed) implements AttemptOutcome {
        public HttpOutcome {
            if (status < 100 || status > 599) {
                throw new IllegalArgumentException("HTTP status out of range: " + status);
            }
            requireNonNegative(latency);
        }

        /** A response the target did not mark as replayed. */
        public HttpOutcome(int status, Duration latency) {
            this(status, latency, false);
        }

        /** @return the status, followed by {@code -replayed} if the target marked it so, for example {@code 200-replayed} */
        public String label() {
            return replayed ? status + "-replayed" : Integer.toString(status);
        }

        /** @return whether the status is 2xx */
        public boolean successful() {
            return status >= 200 && status < 300;
        }
    }

    /**
     * No response within the client's timeout.
     *
     * @param after the timeout that elapsed
     */
    record TimedOut(Duration after) implements AttemptOutcome {
        public TimedOut {
            requireNonNegative(after);
        }
    }

    /**
     * The connection failed before a response.
     *
     * @param reason a short description, never a request or response body
     */
    record ConnectionFailed(String reason) implements AttemptOutcome {
        public ConnectionFailed {
            if (reason == null || reason.isBlank()) {
                throw new IllegalArgumentException("reason must not be blank");
            }
        }
    }

    /** 4xx statuses that ask the client to try again rather than state an outcome. */
    Set<Integer> RETRY_LATER = Set.of(408, 425, 429);

    private static void requireNonNegative(Duration d) {
        if (d == null || d.isNegative()) {
            throw new IllegalArgumentException("duration must be non-null and non-negative: " + d);
        }
    }
}
