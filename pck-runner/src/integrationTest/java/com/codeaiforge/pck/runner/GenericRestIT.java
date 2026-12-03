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
import org.junit.jupiter.params.provider.ValueSource;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * A system the kit has no code for, Formance Ledger v2, driven from {@code targets/formance-ledger.yaml} alone (#25):
 * both controls pass, and each scenario reaches a verdict with a result row per trial. Whether it holds is the
 * system's answer, not the kit's, so only that it was answered is asserted.
 */
@Testcontainers(disabledWithoutDocker = true)
class GenericRestIT {

    static final Path YAML = Path.of("../targets/formance-ledger.yaml");

    @TempDir
    Path results;

    @ParameterizedTest
    @ValueSource(strings = {"F1-S1", "F1-S2", "F1-S4"})
    void aYamlTargetPassesTheControlsAndAnswersTheScenario(String scenario) throws IOException {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        var cmd = PckCommand.commandLine();
        cmd.setOut(new PrintWriter(out, true));
        cmd.setErr(new PrintWriter(err, true));

        int exit = cmd.execute(
                "run",
                scenario,
                "--target",
                "generic-rest",
                "--config",
                YAML.toString(),
                "--n",
                "2",
                "--results",
                results.toString());

        assertThat(exit).as(out + "\n" + err).isIn(PckCommand.OK, PckCommand.REFUTED);
        assertThat(out.toString()).contains("C0     pass").contains("F1-S3  pass");
        try (Stream<Path> files = Files.list(results.resolve(scenario).resolve("formance-ledger-postgres-r1"))) {
            List<String> rows = Files.readAllLines(files.findFirst().orElseThrow());
            assertThat(rows).as(String.join("\n", rows)).hasSize(3);
        }
    }

    @org.junit.jupiter.api.Test
    void seededDefectTheOracleReportsTheDuplicateOnAYamlTarget() {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        var cmd = PckCommand.commandLine();
        cmd.setOut(new PrintWriter(out, true));
        cmd.setErr(new PrintWriter(err, true));

        int exit = cmd.execute(
                "run",
                "F1-S2",
                "--target",
                "generic-rest",
                "--config",
                YAML.toString(),
                "--seeded-defect",
                "--n",
                "2",
                "--results",
                results.toString());

        assertThat(exit).as(out + "\n" + err).isEqualTo(PckCommand.REFUTED);
        assertThat(out.toString()).contains("F1-S2  REFUTED");
        assertThat(results.resolve("F1-S2").resolve("formance-ledger-postgres-r1-seeded-defect"))
                .isDirectory();
    }
}
