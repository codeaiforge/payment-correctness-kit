/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.model;

import java.time.Duration;

/**
 * What the client observed for one attempt. Response bodies are deliberately not kept: they may contain account
 * data, and the verdict never depends on them.
 */
public sealed interface AttemptOutcome
        permits AttemptOutcome.HttpOutcome, AttemptOutcome.TimedOut, AttemptOutcome.ConnectionFailed {

    /**
     * An HTTP response arrived.
     *
     * @param status 100 to 599
     * @param latency time from send to response
     */
    record HttpOutcome(int status, Duration latency) implements AttemptOutcome {
        public HttpOutcome {
            if (status < 100 || status > 599) {
                throw new IllegalArgumentException("HTTP status out of range: " + status);
            }
            requireNonNegative(latency);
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

    private static void requireNonNegative(Duration d) {
        if (d == null || d.isNegative()) {
            throw new IllegalArgumentException("duration must be non-null and non-negative: " + d);
        }
    }
}
