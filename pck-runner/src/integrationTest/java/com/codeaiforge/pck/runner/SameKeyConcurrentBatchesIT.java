/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.runner;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.junit.jupiter.Testcontainers;
import picocli.CommandLine;

/**
 * F1-S7 through the CLI: on Fineract two batches with the same key are sent at once through its Batch API, each in one
 * enclosing transaction; on the reference, which has no such batch, the run is refused before the controls and nothing
 * is written. How many batches commit, and how the losing one is answered, is the study's measurement (its H7), so the
 * verdict is checked to be given, not which.
 */
@Testcontainers(disabledWithoutDocker = true)
class SameKeyConcurrentBatchesIT {

    @TempDir
    Path results;

    static int run(StringWriter out, StringWriter err, String... args) {
        CommandLine cmd = PckCommand.commandLine();
        cmd.setOut(new PrintWriter(out, true));
        cmd.setErr(new PrintWriter(err, true));
        return cmd.execute(args);
    }

    @Test
    void runsOnFineractThroughItsBatchApi() throws IOException {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();

        int exit = run(
                out,
                err,
                "run",
                "F1-S7",
                "--target",
                "fineract",
                "--endpoint",
                "deposit",
                "--n",
                "1",
                "--results",
                results.toString());

        assertThat(exit).as(out + "\n" + err).isIn(0, 4);
        assertThat(out.toString()).containsPattern("F1-S7  (holds  |REFUTED) ");
        try (Stream<Path> files = Files.list(results.resolve("F1-S7").resolve("fineract-postgres-r1-deposit"))) {
            String row = Files.readAllLines(files.findFirst().orElseThrow()).get(1);
            assertThat(row.split(",")[1]).as("one attempt per batch").isEqualTo("2");
        }
    }

    @Test
    void isNotRunOnATargetWithoutABatch() {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();

        int exit = run(out, err, "run", "F1-S7", "--target", "reference", "--n", "1", "--results", results.toString());

        assertThat(exit).isEqualTo(1);
        assertThat(err.toString())
                .contains("reference has no batch in one enclosing transaction: F1-S7 cannot run on it");
        assertThat(results.resolve("C0")).as("not even the controls ran").doesNotExist();
    }
}
