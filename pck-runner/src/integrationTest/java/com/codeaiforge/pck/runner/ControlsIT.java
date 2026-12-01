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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.junit.jupiter.Testcontainers;
import picocli.CommandLine;

/** {@code pck controls --target reference}, end to end against the images in versions.lock. */
@Testcontainers(disabledWithoutDocker = true)
class ControlsIT {

    @TempDir
    Path results;

    @Test
    void bothControlsPassOnTheReferenceTarget() throws IOException {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        CommandLine cmd = PckCommand.commandLine();
        cmd.setOut(new PrintWriter(out, true));
        cmd.setErr(new PrintWriter(err, true));

        int exit = cmd.execute("controls", "--target", "reference", "--n", "3", "--results", results.toString());

        assertThat(exit).as(out + "\n" + err).isZero();
        assertThat(out.toString())
                .contains("C0     pass    3/3 trials executed exactly once with zero drift")
                .contains("F1-S3  pass    3/3 trials show a duplicate");
        for (String scenario : List.of("C0", "F1-S3")) {
            try (Stream<Path> files = Files.list(results.resolve(scenario).resolve("reference-postgres-r1"))) {
                Path csv = files.findFirst().orElseThrow();
                assertThat(Files.readAllLines(csv)).hasSize(4);
                assertThat(Files.isWritable(csv)).as("read-only").isFalse();
            }
        }
    }

    @Test
    void bothControlsPassOnAFineractCellNamedByItsFlags() throws IOException {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        CommandLine cmd = PckCommand.commandLine();
        cmd.setOut(new PrintWriter(out, true));
        cmd.setErr(new PrintWriter(err, true));

        int exit = cmd.execute(
                "controls",
                "--target",
                "fineract",
                "--endpoint",
                "deposit",
                "--n",
                "2",
                "--results",
                results.toString());

        assertThat(exit).as(out + "\n" + err).isZero();
        assertThat(out.toString())
                .contains("C0     pass    2/2 trials executed exactly once with zero drift")
                .contains("F1-S3  pass    2/2 trials show a duplicate");
        for (String scenario : List.of("C0", "F1-S3")) {
            try (Stream<Path> files = Files.list(results.resolve(scenario).resolve("fineract-postgres-r1-deposit"))) {
                assertThat(Files.readAllLines(files.findFirst().orElseThrow())).hasSize(3);
            }
        }
    }
}
