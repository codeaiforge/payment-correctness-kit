/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.runner;

import static org.assertj.core.api.Assertions.assertThat;

import com.codeaiforge.pck.core.model.Attempt;
import com.codeaiforge.pck.core.model.AttemptOutcome;
import com.codeaiforge.pck.core.model.CellId;
import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.model.Money;
import com.codeaiforge.pck.core.model.ScenarioId;
import com.codeaiforge.pck.core.scenario.TrialResult;
import com.codeaiforge.pck.report.SummaryJson;
import com.codeaiforge.pck.scenarios.ScenarioCatalog;
import com.codeaiforge.pck.scenarios.ScenarioDescriptor;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;
import picocli.CommandLine.Model.OptionSpec;

/**
 * What v1.0 promises not to break without a major version (ADR-0031). Each test pins one surface by its literal
 * value: if one fails, the change breaks users' scripts, CI gates or stored results. Change the test only together
 * with a new ADR and, from v1.0 on, a major version. The seed derivation is pinned by {@code SeedsTest}'s reference
 * vectors, and {@code summary.json}'s full shape by {@code ReportTest}'s fixture.
 */
class StableContractTest {

    @TempDir
    Path tmp;

    @Test
    void exitCodes() {
        assertThat(List.of(
                        PckCommand.OK,
                        PckCommand.USAGE,
                        PckCommand.NOT_IMPLEMENTED,
                        PckCommand.CONTROLS_FAILED,
                        PckCommand.REFUTED))
                .containsExactly(0, 1, 2, 3, 4);
    }

    @Test
    void commandsAndTheirOptions() {
        Map<String, List<String>> options = new TreeMap<>();
        PckCommand.commandLine()
                .getSubcommands()
                .forEach((name, cmd) -> options.put(
                        name,
                        cmd.getCommandSpec().options().stream()
                                .map(OptionSpec::longestName)
                                .sorted()
                                .toList()));
        List<String> cell = List.of(
                "--config",
                "--db",
                "--endpoint",
                "--environment",
                "--help",
                "--n",
                "--replicas",
                "--results",
                "--seeded-defect",
                "--target",
                "--version");
        assertThat(options)
                .containsExactlyInAnyOrderEntriesOf(Map.of(
                        "list",
                        List.of("--help", "--version"),
                        "controls",
                        cell,
                        "run",
                        cell,
                        "report",
                        List.of("--help", "--version")));
        CommandLine run = PckCommand.commandLine().getSubcommands().get("run");
        assertThat(run.getCommandSpec().findOption("--db").defaultValue()).isEqualTo("postgres");
        assertThat(run.getCommandSpec().findOption("--n").defaultValue()).isEqualTo("1");
        assertThat(run.getCommandSpec().findOption("--replicas").defaultValue()).isEqualTo("1");
        assertThat(run.getCommandSpec().findOption("--results").defaultValue()).isEqualTo("results");
    }

    @Test
    void scenarioIdsAndWhichAreControls() {
        Map<String, Boolean> catalogue = new TreeMap<>();
        for (ScenarioDescriptor d : ScenarioCatalog.all()) {
            catalogue.put(d.id().value(), d.control());
        }
        assertThat(catalogue)
                .containsExactlyEntriesOf(new TreeMap<>(Map.of(
                        "C0", true,
                        "F1-S1", false,
                        "F1-S2", false,
                        "F1-S3", true,
                        "F1-S4", false,
                        "F1-S5", false,
                        "F1-S6", false,
                        "F1-S7", false,
                        "F1-S8", false)));
    }

    @Test
    void resultFilesTheirPathColumnsAndStatusLabels() throws IOException, URISyntaxException {
        IntentId a = new IntentId(UUID.fromString("00000000-0000-4000-8000-00000000000a"));
        IntentId b = new IntentId(UUID.fromString("00000000-0000-4000-8000-00000000000b"));
        Path file;
        try (ResultWriter out = ResultWriter.create(
                tmp, new ScenarioId("F1-S2"), new CellId("my-psp-postgres-r1"), "20261203T133031Z")) {
            out.write(new TrialResult(
                    a,
                    List.of(
                            new Attempt(a, 1, Instant.EPOCH, new AttemptOutcome.TimedOut(Duration.ofSeconds(5))),
                            new Attempt(a, 2, Instant.EPOCH, new AttemptOutcome.HttpOutcome(200, Duration.ZERO, true))),
                    1,
                    new Money(new BigDecimal("0.00"), Currency.getInstance("EUR")),
                    Optional.of(Duration.ofMillis(5142)),
                    1516817606928530487L));
            out.write(new TrialResult(
                    b,
                    List.of(
                            new Attempt(a, 1, Instant.EPOCH, new AttemptOutcome.ConnectionFailed("reset")),
                            new Attempt(a, 2, Instant.EPOCH, new AttemptOutcome.HttpOutcome(201, Duration.ZERO))),
                    2,
                    new Money(new BigDecimal("2.00"), Currency.getInstance("EUR")),
                    Optional.empty(),
                    -3167492972777815478L));
            file = out.file();
        }
        assertThat(tmp.relativize(file)).hasToString("F1-S2/my-psp-postgres-r1/20261203T133031Z.csv");
        assertThat(Files.readString(file, StandardCharsets.UTF_8))
                .isEqualTo(Files.readString(
                        Path.of(getClass().getResource("/contract/result.csv").toURI()), StandardCharsets.UTF_8));
    }

    @Test
    void runLabels() {
        assertThat(ResultWriter.runLabel(Clock.fixed(Instant.parse("2026-12-03T13:30:31.987Z"), ZoneOffset.UTC)))
                .isEqualTo("20261203T133031Z");
    }

    @Test
    void summaryJsonSchemaVersion() {
        assertThat(SummaryJson.SCHEMA_VERSION).isEqualTo(1);
    }
}
