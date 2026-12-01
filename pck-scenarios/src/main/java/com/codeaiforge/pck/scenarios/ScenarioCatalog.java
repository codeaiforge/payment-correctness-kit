/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.scenarios;

import com.codeaiforge.pck.core.model.ScenarioId;
import com.codeaiforge.pck.core.scenario.Family;
import java.util.List;
import java.util.Optional;

/** The F1 scenario catalogue, in the order of {@code docs/PRODUCT.md} §4. IDs are never reused. */
public final class ScenarioCatalog {

    private static final List<ScenarioDescriptor> ALL = List.of(
            entry(
                    "C0",
                    Family.CONTROL,
                    "No fault, same key, single attempt",
                    "Negative control: zero duplicates, zero drift",
                    true),
            entry("F1-S1", Family.F1, "Same key, N concurrent attempts", "Does exactly one attempt win?", false),
            entry(
                    "F1-S2",
                    Family.F1,
                    "Same key, response lost after commit, retry",
                    "Is the stored result replayed, not re-executed?",
                    false),
            entry(
                    "F1-S3",
                    Family.F1,
                    "No key, response lost after commit, retry",
                    "Positive control: duplicates are expected",
                    true),
            entry(
                    "F1-S4",
                    Family.F1,
                    "Same key, different payload",
                    "Is the second request rejected rather than silently replayed?",
                    false),
            entry(
                    "F1-S5",
                    Family.F1,
                    "Same key after key-store expiry or purge",
                    "Does a late retry execute again?",
                    false),
            entry(
                    "F1-S6",
                    Family.F1,
                    "Process killed between claim and outcome",
                    "Does the client ever get a definitive answer?",
                    false),
            entry("F1-S7", Family.F1, "Same key in concurrent batches", "Does exactly one batch commit?", false),
            entry(
                    "F1-S8",
                    Family.F1,
                    "Recoverable error, then retry with the same key",
                    "Is the key released and the retry executed exactly once?",
                    false));

    private ScenarioCatalog() {}

    /** @return every entry, in catalogue order */
    public static List<ScenarioDescriptor> all() {
        return ALL;
    }

    /** @return the entry with this id, if any */
    public static Optional<ScenarioDescriptor> find(ScenarioId id) {
        return ALL.stream().filter(d -> d.id().equals(id)).findFirst();
    }

    private static ScenarioDescriptor entry(String id, Family family, String title, String question, boolean control) {
        return new ScenarioDescriptor(new ScenarioId(id), family, title, question, control);
    }
}
