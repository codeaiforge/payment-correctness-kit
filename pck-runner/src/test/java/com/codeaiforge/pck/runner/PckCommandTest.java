/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.runner;

import static org.assertj.core.api.Assertions.assertThat;

import com.codeaiforge.pck.scenarios.Question;
import com.codeaiforge.pck.scenarios.ScenarioCatalog;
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

    @ParameterizedTest
    @ValueSource(strings = {"list", "controls", "run", "report"})
    void everySubcommandAnswersHelpWithoutRunningAnything(String command) {
        Result r = run(command, "--help");
        assertThat(r.exit()).isZero();
        assertThat(r.out()).startsWith("Usage: pck " + command).contains("--help");
    }

    @Test
    void anUnknownTargetIsAUsageErrorNamingTheKnownOnes() {
        Result r = run("controls", "--target", "bogus");
        assertThat(r.exit()).isEqualTo(1);
        assertThat(r.err()).contains("Unknown target: bogus (available: fineract, generic-rest, reference)");
    }

    @Test
    void fineractWithoutAnEndpointIsAUsageErrorBeforeAnythingStarts() {
        Result r = run("controls", "--target", "fineract");
        assertThat(r.exit()).isEqualTo(1);
        assertThat(r.err()).contains("fineract: the fineract target needs 'endpoint': repayment, deposit or transfer");
    }

    @Test
    void replicasOnTheReferenceTargetAreAUsageError() {
        Result r = run("controls", "--target", "reference", "--replicas", "3");
        assertThat(r.exit()).isEqualTo(1);
        assertThat(r.err()).contains("one instance");
    }

    @Test
    void anEndpointOnTheReferenceTargetIsAUsageError() {
        Result r = run("controls", "--target", "reference", "--endpoint", "deposit");
        assertThat(r.exit()).isEqualTo(1);
        assertThat(r.err()).contains("drop --endpoint");
    }

    @Test
    void theCellIdComesFromTheFlags() {
        PckCommand.CellOptions cell = new PckCommand.CellOptions();
        cell.db = PckCommand.Db.POSTGRES;
        cell.replicas = 1;
        assertThat(cell.id("reference").value()).isEqualTo("reference-postgres-r1");
        cell.endpoint = "repayment";
        cell.db = PckCommand.Db.MARIADB;
        cell.replicas = 3;
        assertThat(cell.id("fineract").value()).isEqualTo("fineract-mariadb-r3-repayment");
        assertThat(cell.properties(1000, true))
                .containsEntry("trials", "3000")
                .containsEntry("db", "mariadb")
                .containsEntry("replicas", "3")
                .containsEntry("endpoint", "repayment");
        assertThat(cell.properties(10, false)).containsEntry("trials", "20");
        cell.seededDefect = true;
        assertThat(cell.id("fineract").value()).isEqualTo("fineract-mariadb-r3-repayment-seeded-defect");
    }

    @Test
    void aYamlTargetsCellIsNamedAfterItsFile() {
        PckCommand.CellOptions cell = new PckCommand.CellOptions();
        cell.db = PckCommand.Db.POSTGRES;
        cell.replicas = 1;
        cell.config = java.nio.file.Path.of("targets", "formance-ledger.yaml");
        assertThat(cell.id("generic-rest").value()).isEqualTo("formance-ledger-postgres-r1");
        assertThat(cell.properties(1, false).get("config")).endsWith("formance-ledger.yaml");
    }

    @Test
    void aConfigFileNotNamedLikeACellIsAUsageError() {
        Result r = run("controls", "--target", "generic-rest", "--config", "My PSP.yaml");
        assertThat(r.exit()).isEqualTo(1);
        assertThat(r.err()).contains("--config must name a <lower-case-name>.yaml file");
    }

    @Test
    void productionIsRefusedBeforeAnythingStarts() {
        Result r = run("controls", "--target", "reference", "--environment", "PRODUCTION");
        assertThat(r.exit()).isEqualTo(1);
        assertThat(r.err()).contains("--environment PRODUCTION is refused");
    }

    @Test
    void aTargetPckStartsItselfRefusesAnEnvironment() {
        Result r = run("controls", "--target", "reference", "--environment", "STAGING");
        assertThat(r.exit()).isEqualTo(1);
        assertThat(r.err()).contains("drop --environment");
    }

    @Test
    void theReferenceTargetRefusesAConfigFile() {
        Result r = run("controls", "--target", "reference", "--config", "x.yaml");
        assertThat(r.exit()).isEqualTo(1);
        assertThat(r.err()).contains("drop --config");
    }

    @Test
    void theReferenceTargetRefusesMariadb() {
        Result r = run("run", "F1-S2", "--target", "reference", "--db", "mariadb", "--n", "3");
        assertThat(r.exit()).isEqualTo(1);
        assertThat(r.err()).contains("the reference target runs on PostgreSQL only; drop --db");
    }

    @Test
    void everyCataloguedScenarioIsImplementedOrAControl() {
        // Exit 2 stays for a scenario catalogued before it is built; at M2 every one of F1 is.
        assertThat(ScenarioCatalog.all())
                .allSatisfy(d -> assertThat(d.control() || Question.find(d.id()).isPresent())
                        .as(d.id().value())
                        .isTrue());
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
                "controls --target reference --replicas 0",
                "controls --target fineract --endpoint Deposit",
                "run F1-S2",
                "report",
            })
    void usageErrorsExitWithOne(String args) {
        Result r = run(args.isEmpty() ? new String[0] : args.split(" "));
        assertThat(r.exit()).as(r.err()).isEqualTo(1);
    }
}
