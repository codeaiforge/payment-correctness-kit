/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.runner;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.PrintWriter;
import java.io.StringWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import picocli.CommandLine;

class PckCommandTest {

    record Result(int exit, String out, String err) {}

    static Result run(String... args) {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        CommandLine cmd = PckCommand.commandLine();
        cmd.setOut(new PrintWriter(out, true));
        cmd.setErr(new PrintWriter(err, true));
        int exit = cmd.execute(args);
        return new Result(exit, out.toString(), err.toString());
    }

    @Test
    void listPrintsTheCatalogue() {
        Result r = run("list");
        assertThat(r.exit()).isZero();
        assertThat(r.out())
                .isEqualTo(String.join(
                        System.lineSeparator(),
                        "ID     FAMILY   CONTROL  TITLE",
                        "C0     CONTROL  yes      No fault, same key, single attempt",
                        "F1-S1  F1       no       Same key, N concurrent attempts",
                        "F1-S2  F1       no       Same key, response lost after commit, retry",
                        "F1-S3  F1       yes      No key, response lost after commit, retry",
                        "F1-S4  F1       no       Same key, different payload",
                        "F1-S5  F1       no       Same key after key-store expiry or purge",
                        "F1-S6  F1       no       Process killed between claim and outcome",
                        "F1-S7  F1       no       Same key in concurrent batches",
                        "F1-S8  F1       no       Recoverable error, then retry with the same key",
                        ""));
    }

    @Test
    void versionPrintsPckAndAVersion() {
        Result r = run("--version");
        assertThat(r.exit()).isZero();
        assertThat(r.out()).startsWith("pck ");
    }

    @Test
    void anUnknownTargetIsAUsageErrorNamingTheKnownOnes() {
        Result r = run("controls", "--target", "fineract");
        assertThat(r.exit()).isEqualTo(1);
        assertThat(r.err()).contains("Unknown target: fineract (available: reference)");
    }

    @Test
    void runOnMariadbOrReplicasIsNotImplementedBeforeM2() {
        Result r = run("run", "F1-S2", "--target", "reference", "--db", "mariadb", "--replicas", "3", "--n", "3000");
        assertThat(r.exit()).isEqualTo(2);
        assertThat(r.err()).contains("not implemented yet (milestone M2)");
    }

    @Test
    void runOfAScenarioOtherThanTheControlsIsNotImplementedYet() {
        Result r = run("run", "F1-S4", "--target", "reference");
        assertThat(r.exit()).isEqualTo(2);
        assertThat(r.err()).contains("not implemented yet (milestone M1)");
    }

    @Test
    void reportOfAMissingDirectoryIsAUsageError() {
        Result r = run("report", "no-such-results");
        assertThat(r.exit()).isEqualTo(1);
        assertThat(r.err()).contains("Not a directory: no-such-results");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "bogus",
                "controls",
                "controls --target reference --n 0",
                "run C0 --target bogus",
                "run f1-s2 --target reference",
                "run F2-S1 --target reference",
                "run F1-S2 --target reference --n 0",
                "run F1-S2 --target reference --replicas 0",
                "run F1-S2 --target reference --db oracle",
                "run F1-S2",
                "report",
            })
    void usageErrorsExitWithOne(String args) {
        Result r = run(args.isEmpty() ? new String[0] : args.split(" "));
        assertThat(r.exit()).as(r.err()).isEqualTo(1);
    }
}
