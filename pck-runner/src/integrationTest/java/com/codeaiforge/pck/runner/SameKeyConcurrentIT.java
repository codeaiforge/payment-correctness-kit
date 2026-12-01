/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.runner;

import static org.assertj.core.api.Assertions.assertThat;

import com.codeaiforge.pck.core.model.CellId;
import com.codeaiforge.pck.core.scenario.TrialResult;
import com.codeaiforge.pck.core.scenario.Verdict;
import com.codeaiforge.pck.core.target.Environment;
import com.codeaiforge.pck.core.target.IdempotencyBypass;
import com.codeaiforge.pck.core.target.TargetAdapter;
import com.codeaiforge.pck.core.target.TargetConfig;
import com.codeaiforge.pck.core.target.TargetHandle;
import com.codeaiforge.pck.scenarios.SameKeyConcurrent;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.junit.jupiter.Testcontainers;
import picocli.CommandLine;

/** F1-S1 against the reference target: it holds, and with idempotency bypassed the oracle reports duplicates. */
@Testcontainers(disabledWithoutDocker = true)
class SameKeyConcurrentIT {

    @TempDir
    Path results;

    @Test
    void holdsOnTheReferenceTargetAfterTheControls() throws IOException {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        CommandLine cmd = PckCommand.commandLine();
        cmd.setOut(new PrintWriter(out, true));
        cmd.setErr(new PrintWriter(err, true));

        int exit = cmd.execute("run", "F1-S1", "--target", "reference", "--n", "3", "--results", results.toString());

        assertThat(exit).as(out + "\n" + err).isZero();
        assertThat(out.toString())
                .contains("C0     pass")
                .contains("F1-S3  pass")
                .contains("F1-S1  holds   3/3 trials executed at most once");
        try (Stream<Path> files = Files.list(results.resolve("F1-S1").resolve("reference-postgres-r1"))) {
            assertThat(Files.readAllLines(files.findFirst().orElseThrow())).hasSize(4);
        }
    }

    @Test
    void seededDefectTheOracleReportsDuplicatesWhenIdempotencyIsBypassed() throws IOException {
        TargetAdapter adapter = ServiceLoader.load(TargetAdapter.class).stream()
                .map(ServiceLoader.Provider::get)
                .filter(a -> a.name().equals("reference"))
                .findFirst()
                .orElseThrow();
        IdempotencyBypass bypass = adapter.idempotencyBypass().orElseThrow();
        CellId cell = new CellId("reference-postgres-r1");
        SameKeyConcurrent scenario = new SameKeyConcurrent(5);
        try (adapter;
                TargetHandle handle = adapter.start(new TargetConfig("reference", Environment.TEST, Map.of()));
                ResultWriter out = ResultWriter.create(results, scenario.id(), cell, "seeded-defect")) {
            bypass.enable();
            List<TrialResult> trials;
            try {
                trials = new TrialLoop(Clock.systemUTC())
                        .run(scenario, cell, 2, new TrialLoop.Target(adapter, handle, handle.baseUri()), out);
            } finally {
                bypass.disable();
            }
            assertThat(trials).allSatisfy(t -> assertThat(t.executions()).isEqualTo(5));
            assertThat(scenario.judge(trials))
                    .isInstanceOfSatisfying(
                            Verdict.Refuted.class,
                            r -> assertThat(r.summary()).startsWith("0/2 trials executed at most once"));
        }
    }
}
