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
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * F1-S6 through the CLI on both targets, after the controls: every trial's first attempt is killed after the claim and
 * gets no answer. Whether the retries then get one is the study's measurement (its H6 and R6), so the verdict is
 * checked to be given, not which.
 */
@Testcontainers(disabledWithoutDocker = true)
class KillAfterClaimIT {

    @TempDir
    Path results;

    @ParameterizedTest
    @CsvSource({"reference,'',reference-postgres-r1", "fineract,deposit,fineract-postgres-r1-deposit"})
    void runsOnTheTargetAndKillsTheFirstAttempt(String target, String endpoint, String cell) throws IOException {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        var cmd = PckCommand.commandLine();
        cmd.setOut(new PrintWriter(out, true));
        cmd.setErr(new PrintWriter(err, true));
        List<String> args = new ArrayList<>(
                List.of("run", "F1-S6", "--target", target, "--n", "1", "--results", results.toString()));
        if (!endpoint.isEmpty()) {
            args.addAll(List.of("--endpoint", endpoint));
        }

        int exit = cmd.execute(args.toArray(String[]::new));

        assertThat(exit).as(out + "\n" + err).isIn(0, 4);
        assertThat(out.toString()).containsPattern("F1-S6  (holds  |REFUTED) ");
        try (Stream<Path> files = Files.list(results.resolve("F1-S6").resolve(cell))) {
            String row = Files.readAllLines(files.findFirst().orElseThrow()).get(1);
            assertThat(row.split(",")[2]).as("the first attempt was killed").startsWith("connection-failed");
        }
    }
}
