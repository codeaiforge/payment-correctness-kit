/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.runner;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.junit.jupiter.Testcontainers;
import picocli.CommandLine;

/**
 * Fineract on MariaDB, the study's second database (#16): the controls pass on a {@code fineract-mariadb} cell, so the
 * target starts, the oracle and the commit signal read MariaDB, and a lost response is held until its commit.
 */
@Testcontainers(disabledWithoutDocker = true)
class FineractMariaDbIT {

    @TempDir
    Path results;

    @Test
    void theControlsPassOnMariadb() {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        CommandLine cmd = PckCommand.commandLine();
        cmd.setOut(new PrintWriter(out, true));
        cmd.setErr(new PrintWriter(err, true));

        int exit = cmd.execute(
                "controls",
                "--target",
                "fineract",
                "--db",
                "mariadb",
                "--endpoint",
                "deposit",
                "--n",
                "1",
                "--results",
                results.toString());

        assertThat(exit).as(out + "\n" + err).isZero();
        assertThat(out.toString())
                .contains("C0     pass    1/1 trials executed exactly once with zero drift")
                .contains("F1-S3  pass    1/1 trials show a duplicate");
        assertThat(results.resolve("C0").resolve("fineract-mariadb-r1-deposit")).isDirectory();
    }
}
