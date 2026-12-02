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
 * F1-S8 through the CLI: on Fineract the first attempt fails with an error listed as recoverable, then the same key is
 * retried; on the reference, which has no such list, the run is refused before the controls and nothing is written.
 * Whether the retry executes exactly once is the study's measurement (its H8), so the verdict is checked to be given,
 * not which.
 */
@Testcontainers(disabledWithoutDocker = true)
class RecoverableErrorThenRetryIT {

    @TempDir
    Path results;

    static int run(StringWriter out, StringWriter err, String... args) {
        CommandLine cmd = PckCommand.commandLine();
        cmd.setOut(new PrintWriter(out, true));
        cmd.setErr(new PrintWriter(err, true));
        return cmd.execute(args);
    }

    @Test
    void runsOnFineractWithARecoverableError() throws IOException {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();

        int exit = run(
                out,
                err,
                "run",
                "F1-S8",
                "--target",
                "fineract",
                "--endpoint",
                "deposit",
                "--n",
                "1",
                "--results",
                results.toString());

        assertThat(exit).as(out + "\n" + err).isIn(0, 4);
        assertThat(out.toString()).containsPattern("F1-S8  (holds  |REFUTED) ");
        try (Stream<Path> files = Files.list(results.resolve("F1-S8").resolve("fineract-postgres-r1-deposit"))) {
            String row = Files.readAllLines(files.findFirst().orElseThrow()).get(1);
            assertThat(row.split(",")[1]).as("the failed attempt and the retry").isEqualTo("2");
        }
    }

    @Test
    void isNotRunOnATargetWithoutARecoverableFailure() {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();

        int exit = run(out, err, "run", "F1-S8", "--target", "reference", "--n", "1", "--results", results.toString());

        assertThat(exit).isEqualTo(1);
        assertThat(err.toString())
                .contains("reference cannot make an operation fail recoverably: F1-S8 cannot run on it");
        assertThat(results.resolve("C0")).as("not even the controls ran").doesNotExist();
    }
}
