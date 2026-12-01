/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.scenario;

/** A scenario's answer for one run. */
public sealed interface Verdict permits Verdict.Holds, Verdict.Refuted, Verdict.Void {

    /**
     * The property held in every trial.
     *
     * @param summary one line of evidence
     */
    record Holds(String summary) implements Verdict {
        public Holds {
            requireText(summary);
        }
    }

    /**
     * The property failed in at least one trial.
     *
     * @param summary one line of evidence
     */
    record Refuted(String summary) implements Verdict {
        public Refuted {
            requireText(summary);
        }
    }

    /**
     * No verdict: a control failed, so the run proves nothing (invariant 3).
     *
     * @param reason which control failed and how
     */
    record Void(String reason) implements Verdict {
        public Void {
            requireText(reason);
        }
    }

    private static void requireText(String s) {
        if (s == null || s.isBlank()) {
            throw new IllegalArgumentException("verdict text must not be blank");
        }
    }
}
