/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.runner;

import static org.assertj.core.api.Assertions.assertThat;

import com.codeaiforge.pck.core.model.CellId;
import com.codeaiforge.pck.core.scenario.Verdict;
import com.codeaiforge.pck.scenarios.Control;
import com.codeaiforge.pck.scenarios.InMemoryTarget;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ControlGateTest {

    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-01T12:00:00Z"), ZoneOffset.UTC);
    static final CellId CELL = new CellId("in-memory-postgres-r1");

    @TempDir
    Path results;

    ControlGate.Outcome run(InMemoryTarget target, int n) throws IOException {
        return ControlGate.run(
                new TrialLoop(CLOCK),
                new TrialLoop.Target(target, target, target.baseUri()),
                target.faults(),
                CELL,
                n,
                results,
                "run-1");
    }

    long rows(String scenario) throws IOException {
        try (var lines =
                Files.lines(results.resolve(scenario).resolve(CELL.value()).resolve("run-1.csv"))) {
            return lines.count() - 1;
        }
    }

    @Test
    void bothControlsPassOnAnHonestTargetAndEachTrialIsWritten() throws IOException {
        ControlGate.Outcome outcome = run(new InMemoryTarget(), 3);

        assertThat(outcome.results()).extracting(r -> r.id().value()).containsExactly("C0", "F1-S3");
        assertThat(outcome.results()).allMatch(Control.Result::passed);
        assertThat(outcome.voided()).isEmpty();
        assertThat(rows("C0")).isEqualTo(3);
        assertThat(rows("F1-S3")).isEqualTo(3);
    }

    @Test
    void aFailedNegativeControlVoidsTheRunAndThePositiveControlStillRuns() throws IOException {
        ControlGate.Outcome outcome = run(new InMemoryTarget().executeTwice(), 2);

        assertThat(outcome.voided())
                .get()
                .extracting(Verdict.Void::reason)
                .asString()
                .startsWith("C0 failed: 0/2 trials executed exactly once with zero drift")
                .doesNotContain("F1-S3");
        assertThat(rows("F1-S3")).isEqualTo(2);
    }

    @Test
    void aFailedPositiveControlVoidsTheRun() throws IOException {
        ControlGate.Outcome outcome = run(new InMemoryTarget().dedupByReference(), 2);

        assertThat(outcome.voided())
                .get()
                .extracting(Verdict.Void::reason)
                .asString()
                .startsWith("F1-S3 failed: 0/2 trials show a duplicate");
    }
}
