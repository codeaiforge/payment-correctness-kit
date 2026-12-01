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
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * F1-S4 through the CLI on both targets, after the controls. How each target answers the reused key (rejected or
 * replayed) is the study's measurement, so it is checked to be recorded, not what it is.
 */
@Testcontainers(disabledWithoutDocker = true)
class SameKeyDifferentPayloadIT {

    @TempDir
    Path results;

    @ParameterizedTest
    @CsvSource({"reference,'',reference-postgres-r1", "fineract,deposit,fineract-postgres-r1-deposit"})
    void runsOnTheTargetAndRecordsBothRequests(String target, String endpoint, String cell) throws IOException {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        var cmd = PckCommand.commandLine();
        cmd.setOut(new PrintWriter(out, true));
        cmd.setErr(new PrintWriter(err, true));
        List<String> args = new java.util.ArrayList<>(
                List.of("run", "F1-S4", "--target", target, "--n", "2", "--results", results.toString()));
        if (!endpoint.isEmpty()) {
            args.addAll(List.of("--endpoint", endpoint));
        }

        int exit = cmd.execute(args.toArray(String[]::new));

        assertThat(exit).as(out + "\n" + err).isZero();
        assertThat(out.toString()).contains("F1-S4  holds   2/2 trials executed the key once; second request: ");
        try (Stream<Path> files = Files.list(results.resolve("F1-S4").resolve(cell))) {
            List<String> rows = Files.readAllLines(files.findFirst().orElseThrow());
            assertThat(rows).hasSize(3);
            assertThat(rows.subList(1, 3))
                    .allSatisfy(row -> assertThat(row.split(",")[1]).isEqualTo("2"));
        }
    }
}
